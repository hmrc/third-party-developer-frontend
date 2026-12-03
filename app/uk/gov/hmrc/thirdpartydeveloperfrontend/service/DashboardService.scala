/*
 * Copyright 2025 HM Revenue & Customs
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

package uk.gov.hmrc.thirdpartydeveloperfrontend.service

import java.time.Clock
import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

import uk.gov.hmrc.http.HeaderCarrier

import uk.gov.hmrc.apiplatform.modules.applications.core.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.services.{ApplicationLogger, ClockNow}
import uk.gov.hmrc.apiplatform.modules.organisations.domain.models.Organisation
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.{ApiPlatformDeskproConnector, OrganisationConnector}
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.DeskproTicket
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.controllers.ApplicationSummary

@Singleton
class DashboardService @Inject() (
    organisationConnector: OrganisationConnector,
    appSvc: AppsByTeamMemberService,
    deskproConnector: ApiPlatformDeskproConnector,
    val clock: Clock
  )(using val ec: ExecutionContext
  ) extends ClockNow with ApplicationLogger {

  def fetchApplicationList(userId: UserId)(using HeaderCarrier): Future[Seq[ApplicationSummary]] = {

    def createDashboardAppList(prodAppList: Seq[ApplicationWithSubscriptions], sandboxAppList: Seq[ApplicationWithSubscriptions]): Seq[ApplicationSummary] = {
      val combinedApps = prodAppList ++ sandboxAppList;
      // Filter out any apps that don't have a state of production or pre-production, sort by created date (descending) and take the first 5
      combinedApps.filter(app => app.details.isInPreProductionOrProduction).map(app => ApplicationSummary.from(app, userId)).sorted.take(5)
    }

    for {
      productionApps <- appSvc.fetchAppsByTeamMember(Environment.Production)(userId)
      sandboxApps    <- appSvc.fetchAppsByTeamMember(Environment.Sandbox)(userId)
      combinedAppList = createDashboardAppList(productionApps, sandboxApps)
    } yield combinedAppList
  }

  def fetchTicketsForUser(email: LaxEmailAddress)(using hc: HeaderCarrier): Future[Option[List[DeskproTicket]]] = {
    val unresolvedTicketsFuture = deskproConnector.getTicketsForUser(email, None, hc)
    val resolvedTicketsFuture   = deskproConnector.getTicketsForUser(email, Some("resolved"), hc)

    (for {
      unresolvedTickets <- unresolvedTicketsFuture
      resolvedTickets   <- resolvedTicketsFuture
    } yield Some((unresolvedTickets ++ resolvedTickets).sortBy(_.dateLastUpdated)(Ordering[java.time.Instant].reverse).take(5)))
      .recover { case NonFatal(e) =>
        logger.warn("Unable to fetch support requests", e)
        None
      }
  }

  def fetchOrganisationsByUserId(userId: UserId)(using HeaderCarrier): Future[Seq[Organisation]] = {
    organisationConnector.fetchOrganisationsByUserId(userId)
  }
}
