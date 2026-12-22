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

package uk.gov.hmrc.thirdpartydeveloperfrontend.controllers.controlledapiaccess

import javax.inject.{Inject, Singleton}
import scala.concurrent.ExecutionContext

import views.helper.EnvironmentNameService
import views.html.controlledapiaccess.*

import play.api.data.Form
import play.api.data.Forms.{mapping, optional, set, text}
import play.api.libs.crypto.CookieSigner
import play.api.mvc.{Action, AnyContent, MessagesControllerComponents}

import uk.gov.hmrc.apiplatform.modules.common.domain.models.{ApiVersionNbr, Environment}
import uk.gov.hmrc.thirdpartydeveloperfrontend.config.{ApplicationConfig, ErrorHandler}
import uk.gov.hmrc.thirdpartydeveloperfrontend.controllers.LoggedInController
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.controllers.ApplicationSummary
import uk.gov.hmrc.thirdpartydeveloperfrontend.service.*

object ControlledApiAccessController {

  case class ControlledApiAccessItsaForm(
      application: String,
      stage: Option[String],
      ai: Option[String],
      organisationName: Option[String],
      tradingName: Option[String],
      sri: Option[String],
      organisationType: Option[String],
      companiesHouse: Option[String],
      taxRef: Option[String],
      address: Option[String],
      functionality: Option[Set[String]],
      users: Option[String],
      contact: Option[String],
      support: Option[String],
      continuity: Option[String],
      refusal: Option[String],
      suspended: Option[String]
    )

  object ControlledApiAccessItsaForm {

    def form: Form[ControlledApiAccessItsaForm] = Form(
      mapping(
        "application"      -> text,
        "stage"            -> optional(text),
        "ai"               -> optional(text),
        "organisationName" -> optional(text),
        "tradingName"      -> optional(text),
        "sri"              -> optional(text),
        "organisationType" -> optional(text),
        "companiesHouse"   -> optional(text),
        "taxRef"           -> optional(text),
        "address"          -> optional(text),
        "functionality"    -> optional(set(text)),
        "users"            -> optional(text),
        "contact"          -> optional(text),
        "support"          -> optional(text),
        "continuity"       -> optional(text),
        "refusal"          -> optional(text),
        "suspended"        -> optional(text)
      )(ControlledApiAccessItsaForm.apply)(s =>
        Some(
          s.application,
          s.stage,
          s.ai,
          s.organisationName,
          s.tradingName,
          s.sri,
          s.organisationType,
          s.companiesHouse,
          s.taxRef,
          s.address,
          s.functionality,
          s.users,
          s.contact,
          s.support,
          s.continuity,
          s.refusal,
          s.suspended
        )
      )
    )
  }
}

@Singleton
class ControlledApiAccessController @Inject() (
    val errorHandler: ErrorHandler,
    val sessionService: SessionService,
    val cookieSigner: CookieSigner,
    controlledApiAccessItsaView: ControlledApiAccessItsaView,
    controlledApiAccessItsaConfirmView: ControlledApiAccessItsaConfirmView,
    mcc: MessagesControllerComponents,
    appSvc: AppsByTeamMemberService,
    subscriptionsService: SubscriptionsService
  )(using val ec: ExecutionContext,
    val appConfig: ApplicationConfig,
    val environmentNameService: EnvironmentNameService
  ) extends LoggedInController(mcc) {

  import ControlledApiAccessController.ControlledApiAccessItsaForm

  val controlledApiAccessItsaForm: Form[ControlledApiAccessItsaForm] = ControlledApiAccessItsaForm.form

  def itsaQuestionsPage(): Action[AnyContent] = loggedInAction { implicit request =>
    appSvc.fetchAppsByTeamMember(Environment.Sandbox)(request.userId).map(apps =>
      Ok(controlledApiAccessItsaView(controlledApiAccessItsaForm, apps.map(app => ApplicationSummary.from(app, request.userId))))
    )
  }

  def itsaQuestionsAction(): Action[AnyContent] = loggedInAction { implicit request =>
    controlledApiAccessItsaForm.bindFromRequest().fold(
      formWithErrors => {
        appSvc.fetchAppsByTeamMember(Environment.Sandbox)(request.userId).map(apps =>
          BadRequest(controlledApiAccessItsaView(formWithErrors, apps.map(app => ApplicationSummary.from(app, request.userId))))
        )
      },
      controlledApiAccessItsaData => {

        for {
          apps <- appSvc.fetchAppsByTeamMember(Environment.Sandbox)(request.userId)
          _    <- subscriptionsService.requestApiSubscription(request.userSession, apps.head.asAppWithCollaborators, "apiName", ApiVersionNbr("1.0"))
        } yield (Ok(controlledApiAccessItsaConfirmView()))

      }
    )
  }
}
