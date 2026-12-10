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

package uk.gov.hmrc.thirdpartydeveloperfrontend.controllers

import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

import views.html.*

import play.api.libs.crypto.CookieSigner
import play.api.mvc.{MessagesControllerComponents, Request}
import uk.gov.hmrc.http.{BadRequestException, HeaderCarrier}
import uk.gov.hmrc.play.bootstrap.controller.WithUrlEncodedOnlyFormBinding

import uk.gov.hmrc.apiplatform.modules.common.domain.models.LaxEmailAddress.StringSyntax.toLaxEmail
import uk.gov.hmrc.apiplatform.modules.common.services.ApplicationLogger
import uk.gov.hmrc.apiplatform.modules.tpd.core.dto.RegistrationRequest
import uk.gov.hmrc.apiplatform.modules.tpd.domain.models.{EmailAlreadyInUse, RegistrationSuccessful}
import uk.gov.hmrc.thirdpartydeveloperfrontend.config.{ApplicationConfig, ErrorHandler, InvalidEmailDomainsConfig}
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.ThirdPartyDeveloperConnector
import uk.gov.hmrc.thirdpartydeveloperfrontend.service.SessionService

@Singleton
class Registration @Inject() (
    override val sessionService: SessionService,
    val connector: ThirdPartyDeveloperConnector,
    val errorHandler: ErrorHandler,
    mcc: MessagesControllerComponents,
    val cookieSigner: CookieSigner,
    registrationView: RegistrationView,
    signInView: SignInView,
    accountVerifiedView: AccountVerifiedView,
    expiredVerificationLinkView: ExpiredVerificationLinkView,
    confirmationView: ConfirmationView,
    resendConfirmationView: ResendConfirmationView,
    invalidEmailDomainsConfig: InvalidEmailDomainsConfig
  )(using val ec: ExecutionContext,
    val appConfig: ApplicationConfig
  ) extends LoggedOutController(mcc) with ApplicationLogger with WithUrlEncodedOnlyFormBinding {

  import ErrorFormBuilder.CommonGlobalErrorsSyntax
  import play.api.data._

  val regForm: Form[RegisterForm] = RegistrationForm.form

  def registration() = loggedOutAction { implicit request =>
    Future.successful(Ok(registrationView(regForm)))
  }

  def register() = Action.async {
    implicit request =>
      val requestForm: Form[RegisterForm] = regForm.bindFromRequest()
      requestForm.fold(
        formWithErrors => {
          Future.successful(BadRequest(registrationView(
            formWithErrors.firstnameGlobal().lastnameGlobal().emailaddressGlobal().passwordGlobal().passwordNoMatchField()
          )))
        },
        userData => {
          if (invalidEmailDomainsConfig.domains.contains(userData.emailaddress.split("@").last)) {
            Future.successful(BadRequest(registrationView(requestForm.emailAddressUsingInvalidDomain)))
          } else {
            val registration =
              RegistrationRequest(userData.emailaddress.toLaxEmail, userData.password, userData.firstName.trim, userData.lastName.trim)
            connector.register(registration).map {
              case RegistrationSuccessful => Redirect(routes.Registration.confirmation()).addingToSession("email" -> userData.emailaddress)
              case EmailAlreadyInUse      => BadRequest(registrationView(requestForm.emailAddressAlreadyInUse))
            }
          }
        }
      )
  }

  def resendVerification = Action.async {
    implicit request =>
      request.session.get("email").fold(Future.successful(BadRequest(signInView("Sign in", LoginForm.form)))) { email =>
        connector.resendVerificationEmail(email.toLaxEmail)
          .map(_ => Redirect(routes.Registration.confirmation()))
          .recoverWith {
            case NonFatal(e) => {
              logger.warn(s"resendVerification failed with ${e.getMessage}")
              errorHandler.notFoundTemplate.map(x => NotFound(x).removingFromSession("email"))
            }
          }
      }
  }

  def ensureLoggedOut(using request: Request[?], hc: HeaderCarrier) = {
    extractUserSessionIdFromCookie(request)
      .map(sessionService.destroy)
      .getOrElse(Future.successful(()))
  }

  def verify(code: String) = Action.async { implicit request =>
    (for {
      _ <- ensureLoggedOut
      _ <- connector.verify(code)
    } yield Ok(accountVerifiedView())) recover {
      case _: BadRequestException => BadRequest(expiredVerificationLinkView())
    }
  }

  def confirmation = Action.async {
    implicit request =>
      Future.successful(Ok(confirmationView()))
  }

  def resendConfirmation = Action.async {
    implicit request =>
      Future.successful(Ok(resendConfirmationView()))
  }
}
