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
import views.html.*

import play.api.test.FakeRequest
import play.api.test.Helpers.*

import uk.gov.hmrc.apiplatform.modules.applications.core.domain.models.{ApplicationWithCollaboratorsFixtures, CollaboratorData}
import uk.gov.hmrc.apiplatform.modules.common.domain.models.OrganisationId
import uk.gov.hmrc.apiplatform.modules.organisations.domain.models.{Collaborators, Organisation, OrganisationName}
import uk.gov.hmrc.thirdpartydeveloperfrontend.config.ErrorHandler
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.DeskproTicket
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.controllers.ApplicationSummary
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.service.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.utils.WithCSRFAddToken

class DashboardControllerSpec
    extends BaseControllerSpec
    with WithCSRFAddToken {

  trait Setup
      extends DashboardServiceMockModule
      with ApplicationWithCollaboratorsFixtures {

    val dashboardView = app.injector.instanceOf[DashboardView]

    implicit val environmentNameService: EnvironmentNameService = new EnvironmentNameService(appConfig)

    val dashboardController = new DashboardController(
      mock[ErrorHandler],
      sessionServiceMock,
      cookieSigner,
      dashboardView,
      mcc,
      DashboardServiceMock.aMock
    )

    val sessionId   = adminSession.sessionId
    val userSession = adminSession

    val userId       = CollaboratorData.Administrator.one.userId
    val orgId        = OrganisationId.random
    val organisation = Organisation(orgId, OrganisationName("My org"), Organisation.OrganisationType.UkLimitedCompany, instant, Set(Collaborators.Member(userId)))

  }

  "get dashboard page" should {

    "return the dashboard page with the user logged in" in new Setup {
      val prodSummary = ApplicationSummary.from(standardApp, userSession.developer.userId)
      val apps        = Seq(prodSummary)
      val orgs        = Seq(organisation)

      DashboardServiceMock.FetchApplicationList.thenReturn(apps)
      DashboardServiceMock.FetchOrganisationsByUserId.thenReturn(orgs)
      DashboardServiceMock.FetchTicketsForUser.thenReturn(Some(List.empty))

      private val result = dashboardController.home()(loggedInAdminRequest)

      status(result) shouldBe OK
      contentAsString(result) should include(userSession.developer.displayedName)
      contentAsString(result) should include("Your organisations")
      contentAsString(result) should include(organisation.organisationName.value)
      contentAsString(result) should include("Sign out")
      contentAsString(result) should include(standardApp.name.toString)
      contentAsString(result) should not include "Sign in"
    }

    "return the dashboard page without the orgs tile if the user has no orgs" in new Setup {
      val prodSummary = ApplicationSummary.from(standardApp, userSession.developer.userId)
      val apps        = Seq(prodSummary)
      val orgs        = Seq.empty

      DashboardServiceMock.FetchApplicationList.thenReturn(apps)
      DashboardServiceMock.FetchOrganisationsByUserId.thenReturn(orgs)
      DashboardServiceMock.FetchTicketsForUser.thenReturn(Some(List.empty))

      private val result = dashboardController.home()(loggedInAdminRequest)

      status(result) shouldBe OK
      contentAsString(result) should include(userSession.developer.displayedName)
      contentAsString(result) shouldNot include("Your organisations")
      contentAsString(result) should include("Sign out")
      contentAsString(result) should include(standardApp.name.toString)
      contentAsString(result) should not include "Sign in"
    }

    "return the dashboard page with the support requests tile" in new Setup {
      val ticket  =
        DeskproTicket(3432, "SDST-2025XON927", 61, userSession.developer.email, "awaiting_user", instant, Instant.parse("2025-06-03T23:30:00Z"), None, "Support enquiry", List.empty)
      val tickets = List(ticket, ticket.copy(id = 1041, ref = "SDST-2024LTN085", status = "resolved"))
      DashboardServiceMock.FetchApplicationList.thenReturn(Seq.empty)
      DashboardServiceMock.FetchOrganisationsByUserId.thenReturn(Seq(organisation))
      DashboardServiceMock.FetchTicketsForUser.thenReturn(Some(tickets))

      private val result = dashboardController.home()(loggedInAdminRequest)

      status(result) shouldBe OK
      contentAsString(result) should include("Your support requests")
      contentAsString(result) should include(ticket.subject)
      contentAsString(result) should include(ticket.ref)
      contentAsString(result) should include("View all support requests")
      contentAsString(result) should include("4 June 2025")
      contentAsString(result) should include("We need your reply")
      contentAsString(result) should include("Resolved")
      contentAsString(result) should include(s"${appConfig.devhubSupportFrontendUrl}/devhub-support/ticket/${ticket.id}")
    }

    "return the dashboard page with the support requests tile and no tickets" in new Setup {
      DashboardServiceMock.FetchApplicationList.thenReturn(Seq.empty)
      DashboardServiceMock.FetchOrganisationsByUserId.thenReturn(Seq(organisation))
      DashboardServiceMock.FetchTicketsForUser.thenReturn(Some(List.empty))

      private val result = dashboardController.home()(loggedInAdminRequest)

      status(result) shouldBe OK
      contentAsString(result) should include("Your support requests")
      contentAsString(result) should include("View all support requests")
      contentAsString(result) should include("Create a new support request")
    }

    "return the dashboard page with the can't load message when the support requests cannot be fetched" in new Setup {
      DashboardServiceMock.FetchApplicationList.thenReturn(Seq.empty)
      DashboardServiceMock.FetchOrganisationsByUserId.thenReturn(Seq(organisation))
      DashboardServiceMock.FetchTicketsForUser.thenReturn(None)

      private val result = dashboardController.home()(loggedInAdminRequest)

      status(result) shouldBe OK
      contentAsString(result) should include("Your support requests")
      contentAsString(result) should include("We can’t load your support requests at the moment")
      contentAsString(result) shouldNot include("View all support requests")
      contentAsString(result) should include("Create a new support request")
    }

    "return to the login page when the user is not logged in" in new Setup {
      val request = FakeRequest()

      private val result = dashboardController.home()(request)

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some("/developer/login")
    }
  }
}
