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

import java.time.Instant
import scala.concurrent.ExecutionContext.Implicits.global

import views.helper.EnvironmentNameService
import views.html.controlledapiaccess.*

import play.api.test.FakeRequest
import play.api.test.Helpers.*

import uk.gov.hmrc.apiplatform.modules.applications.core.domain.models.{ApplicationWithSubscriptionsData, ApplicationWithSubscriptionsFixtures, CollaboratorData}
import uk.gov.hmrc.apiplatform.modules.common.domain.models.{ApplicationId, Environment}
import uk.gov.hmrc.apiplatform.modules.organisations.domain.models.{Collaborators, Organisation, OrganisationName}
import uk.gov.hmrc.thirdpartydeveloperfrontend.config.ErrorHandler
import uk.gov.hmrc.thirdpartydeveloperfrontend.controllers.controlledapiaccess.ControlledApiAccessController
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.DeskproTicket
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.controllers.ApplicationSummary
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.service.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.utils.WithCSRFAddToken

class ControlledApiAccessControllerSpec
    extends BaseControllerSpec
    with WithCSRFAddToken {

  trait Setup
      extends AppsByTeamMemberServiceMock
      with SubscriptionsServiceMockModule
      with ApplicationWithSubscriptionsFixtures {

    val controlledApiAccessItsaView        = app.injector.instanceOf[ControlledApiAccessItsaView]
    val controlledApiAccessItsaConfirmView = app.injector.instanceOf[ControlledApiAccessItsaConfirmView]

    implicit val environmentNameService: EnvironmentNameService = new EnvironmentNameService(appConfig)

    val controlledApiAccessController = new ControlledApiAccessController(
      mock[ErrorHandler],
      sessionServiceMock,
      cookieSigner,
      controlledApiAccessItsaView,
      controlledApiAccessItsaConfirmView,
      mcc,
      appsByTeamMemberServiceMock,
      SubscriptionsServiceMock.aMock
    )

    val sessionId   = adminSession.sessionId
    val userSession = adminSession

    val userId = CollaboratorData.Administrator.one.userId

  }

  "get controlled API access page" should {
    "return the page with the user logged in" in new Setup {

      fetchAppsByTeamMemberReturns(Environment.Sandbox)(Seq(ApplicationWithSubscriptionsData.one))

      private val result = controlledApiAccessController.itsaQuestionsPage()(loggedInAdminRequest.withCSRFToken)

      status(result) shouldBe OK
      contentAsString(result) should include("Controlled API Access - Income Tax Self Assessment (ITSA)")
    }
  }
}
