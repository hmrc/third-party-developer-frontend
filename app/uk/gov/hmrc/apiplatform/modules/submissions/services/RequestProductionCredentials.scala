/*
 * Copyright 2023 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.apiplatform.modules.submissions.services

import java.time.Clock
import javax.inject.{Inject, Singleton}
import scala.concurrent.Future.successful
import scala.concurrent.{ExecutionContext, Future}

import cats.data.NonEmptyList

import uk.gov.hmrc.http.HeaderCarrier

import uk.gov.hmrc.apiplatform.modules.apis.domain.models.ServiceName
import uk.gov.hmrc.apiplatform.modules.applications.access.domain.models.Access
import uk.gov.hmrc.apiplatform.modules.applications.core.domain.models.ApplicationWithCollaborators
import uk.gov.hmrc.apiplatform.modules.commands.applications.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.domain.models.{Actors, ApiContext}
import uk.gov.hmrc.apiplatform.modules.common.services.{ApplicationLogger, ClockNow, EitherTHelper}
import uk.gov.hmrc.apiplatform.modules.submissions.connectors.ThirdPartyApplicationSubmissionsConnector
import uk.gov.hmrc.apiplatform.modules.submissions.domain.models.{ErrorDetails, Submission}
import uk.gov.hmrc.apiplatform.modules.tpd.session.domain.models.UserSession
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.ServiceNowConnector.{CredRequest, SNSubscriptions}
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.apidefinitions.APISubscriptionStatus
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.CreateTicketRequest

@Singleton
class RequestProductionCredentials @Inject() (
    tpaConnector: ThirdPartyApplicationSubmissionsConnector,
    apmCmdModule: ApmConnectorCommandModule,
    apmConnectorApplicationModule: ApmConnectorApplicationModule,
    apiPlatformDeskproConnector: ApiPlatformDeskproConnector,
    serviceNowConnector: ServiceNowConnector,
    config: RequestProductionCredentials.Config,
    val clock: Clock
  )(using val ec: ExecutionContext
  ) extends ClockNow with ApplicationLogger {

  def requestProductionCredentials(
      application: ApplicationWithCollaborators,
      requestedBy: UserSession,
      requesterIsResponsibleIndividual: Boolean,
      isNewTouUplift: Boolean,
      subscriptions: List[APISubscriptionStatus]
    )(using HeaderCarrier
    ): Future[Either[ErrorDetails, ApplicationWithCollaborators]] = {

    def getCommand() = {
      if (isNewTouUplift) {
        ApplicationCommands.SubmitTermsOfUseApproval(
          Actors.AppCollaborator(requestedBy.developer.email),
          instant,
          requestedBy.developer.displayedName,
          requestedBy.developer.email
        )
      } else {
        ApplicationCommands.SubmitApplicationApprovalRequest(
          Actors.AppCollaborator(requestedBy.developer.email),
          instant,
          requestedBy.developer.displayedName,
          requestedBy.developer.email
        )
      }
    }

    def handleCmdSuccess(app: ApplicationWithCollaborators) = {
      val ET = EitherTHelper.make[ErrorDetails]
      (for {
        submission: Submission <- ET.fromOptionF(tpaConnector.fetchLatestSubmission(app.id), ErrorDetails("submitSubmission001", s"No submission record found for ${app.id}"))
        _                      <- ET.liftF(createDeskproTicketIfNeeded(
                                    app,
                                    requestedBy,
                                    requesterIsResponsibleIndividual,
                                    isNewTouUplift,
                                    submission.status.isGranted,
                                    submission,
                                    subscriptions
                                  ))
      } yield app).value

    }

    def handleCmdResult(app: ApplicationWithCollaborators, dispatchResult: Either[NonEmptyList[CommandFailure], DispatchSuccessResult]) = {
      dispatchResult match {
        case Right(successResult)                       => handleCmdSuccess(successResult.applicationResponse)
        case Left(errors: NonEmptyList[CommandFailure]) =>
          val errString = errors.toList.map(error => CommandFailures.describe(error)).mkString(", ")
          logger.warn(s"Command failure for ${app.id}: ${errString.toString()}")
          successful(Left(ErrorDetails("submitSubmission001", s"Submission failed - $errString")))
      }
    }

    for {
      dispatchResult <- apmCmdModule.dispatch(application.id, getCommand(), Set.empty)
      result         <- handleCmdResult(application, dispatchResult) // if passed then continue else deal with errors

    } yield result

  }

  private def createDeskproTicketIfNeeded(
      app: ApplicationWithCollaborators,
      requestedBy: UserSession,
      requesterIsResponsibleIndividual: Boolean,
      isNewTouUplift: Boolean,
      isSubmissionPassed: Boolean,
      submission: Submission,
      subscriptions: List[APISubscriptionStatus]
    )(using hc: HeaderCarrier
    ): Future[Option[String]] = {
    if (requesterIsResponsibleIndividual) {
      if (isNewTouUplift) {
        if (isSubmissionPassed) {
          // Don't create a Deskpro ticket if the submission passed when it was automatically marked
          Future.successful(None)
        } else {
          val ticket = CreateTicketRequest.createForTermsOfUseUplift(requestedBy.developer.displayedName, requestedBy.developer.email, app.name, app.id)
          apiPlatformDeskproConnector.createTicket(ticket, hc)
        }
      } else {
        val extraInfo = formatExtraInfo(app, submission, subscriptions)
        for {
          subordinateApp: Option[ApplicationWithCollaborators] <- apmConnectorApplicationModule.fetchLinkedSubordinateApplication(app.id)
          ticket                                                = CreateTicketRequest.createForRequestProductionCredentials(
                                                                    requestedBy.developer.displayedName,
                                                                    requestedBy.developer.email,
                                                                    app.name,
                                                                    app.id,
                                                                    Some(extraInfo),
                                                                    subordinateApp.map(_.id.toString)
                                                                  )
          snStatus                                             <- if (subscriptions.filter(_.subscribed).exists(sub => config.serviceNowServiceNames.contains(sub.serviceName)))
                                                                    serviceNowConnector.createCredRequest(CredRequest(
                                                                      app.id,
                                                                      app.name,
                                                                      subordinateApp.map(_.id),
                                                                      subscriptions.map(sub => SNSubscriptions(sub.serviceName, sub.apiVersion.versionNbr)),
                                                                      requestedBy.developer.email,
                                                                      requestedBy.developer.firstName,
                                                                      requestedBy.developer.lastName,
                                                                      requestedBy.developer.userId
                                                                    ))
                                                                  else Future.successful(None)
          ticketRef                                            <- if (subscriptions.filter(_.subscribed).exists(sub => !config.serviceNowServiceNames.contains(sub.serviceName)))
                                                                    apiPlatformDeskproConnector.createTicket(ticket, hc)
                                                                  else Future.successful(None)
        } yield ticketRef
      }
    } else {
      // Don't create a Deskpro ticket if the requester is not the responsible individual
      Future.successful(None)
    }
  }

  private def formatExtraInfo(app: ApplicationWithCollaborators, submission: Submission, subscriptions: List[APISubscriptionStatus]): String = {
    val status                           = submission.latestInstance.status.toString.takeWhile(_ != '(')
    val inHouseOrCommercial              = app.access match {
      case Access.Standard(_, _, _, _, _, Some(sellResellOrDistribute), _) =>
        if (sellResellOrDistribute.value == "Yes") "Commercial developer" else "In House developer"
      case _                                                               => ""
    }
    val subs: Seq[APISubscriptionStatus] = subscriptions.filter(_.subscribed)
    val subsList                         = subs
      .filter(sub => sub.name != null && sub.name.trim.nonEmpty)
      .map(sub => s"<li>${sub.name} ${sub.apiVersion.versionNbr} (${sub.apiVersion.status})</li>").mkString("")
    val subscriptionsHtml                = if (subs.nonEmpty) s"Subscriptions:<br><ul style='font-size: inherit;'>$subsList</ul>" else ""

    s"""<div>
       |  ToU - $status<br>
       |  $inHouseOrCommercial<br>
       |  $subscriptionsHtml
       |</div>""".stripMargin
  }
}

object RequestProductionCredentials {
  case class Config(serviceNowServiceNames: Set[ServiceName])
}
