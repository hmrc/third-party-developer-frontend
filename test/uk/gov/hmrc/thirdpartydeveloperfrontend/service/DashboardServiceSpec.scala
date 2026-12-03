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

package uk.gov.hmrc.thirdpartydeveloperfrontend.service

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future.{failed, successful}

import uk.gov.hmrc.http.HeaderCarrier

import uk.gov.hmrc.apiplatform.modules.applications.core.domain.models.{
  ApplicationWithSubscriptions,
  ApplicationWithSubscriptionsData,
  ApplicationWithSubscriptionsFixtures,
  CollaboratorData
}
import uk.gov.hmrc.apiplatform.modules.common.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.utils.FixedClock
import uk.gov.hmrc.apiplatform.modules.organisations.domain.models.{Collaborators, Organisation, OrganisationName}
import uk.gov.hmrc.thirdpartydeveloperfrontend.builder.SubscriptionsBuilder
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.DeskproTicket
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.connectors.ThirdPartyOrchestratorConnectorMockModule
import uk.gov.hmrc.thirdpartydeveloperfrontend.testdata.CommonSessionFixtures
import uk.gov.hmrc.thirdpartydeveloperfrontend.utils.AsyncHmrcSpec

class DashboardServiceSpec extends AsyncHmrcSpec
    with SubscriptionsBuilder
    with ApplicationWithSubscriptionsFixtures
    with CommonSessionFixtures
    with FixedClock {

  trait Setup extends FixedClock with ThirdPartyOrchestratorConnectorMockModule {
    given hc: HeaderCarrier = HeaderCarrier()

    val mockOrganisationConnector: OrganisationConnector = mock[OrganisationConnector]
    val mockApiPlatformDeskproConnector                  = mock[ApiPlatformDeskproConnector]
    val mockAppsByTeamMemberService                      = mock[AppsByTeamMemberService]

    val dashboardService = new DashboardService(
      mockOrganisationConnector,
      new AppsByTeamMemberService(ThirdPartyOrchestratorConnectorMock.aMock),
      mockApiPlatformDeskproConnector,
      clock
    )
  }

  val productionApplication: ApplicationWithSubscriptions = ApplicationWithSubscriptionsData.one

  val sandboxApplicationId = ApplicationId.random

  val sandboxApplication: ApplicationWithSubscriptions = productionApplication.withId(sandboxApplicationId).inSandbox()

  val userId = CollaboratorData.Administrator.one.userId

  val orgId        = OrganisationId.random
  val organisation = Organisation(orgId, OrganisationName("My org"), Organisation.OrganisationType.UkLimitedCompany, instant, Set(Collaborators.Member(userId)))

  "get the list of applications for the given user" should {
    "successfully return the list of applications" in new Setup {
      ThirdPartyOrchestratorConnectorMock.Query.returnsFor(Environment.Production)(Seq(productionApplication))
      ThirdPartyOrchestratorConnectorMock.Query.returnsFor(Environment.Sandbox)(Seq(sandboxApplication))

      val result = await(dashboardService.fetchApplicationList(userId))

      result.size shouldBe 2
    }
  }

  "fetchTicketsForUser" should {
    "return the 5 most recently updated tickets across unresolved and resolved" in new Setup {
      val email             = LaxEmailAddress("bob@example.com")
      val ticket            = DeskproTicket(1, "SDST-2025XON927", 61, email, "awaiting_agent", instant, instant, None, "Support enquiry", List.empty)
      val tickets           = (1 to 6).map(id => ticket.copy(id = id, dateLastUpdated = instant.plusSeconds(id)))
      val unresolvedTickets = List(tickets(2), tickets(0), tickets(4))
      val resolvedTickets   = List(tickets(3), tickets(5), tickets(1)).map(_.copy(status = "resolved"))
      when(mockApiPlatformDeskproConnector.getTicketsForUser(eqTo(email), eqTo(None), *)).thenReturn(successful(unresolvedTickets))
      when(mockApiPlatformDeskproConnector.getTicketsForUser(eqTo(email), eqTo(Some("resolved")), *)).thenReturn(successful(resolvedTickets))

      val result = await(dashboardService.fetchTicketsForUser(email))

      result shouldBe Some(List(resolvedTickets(1), unresolvedTickets(2), resolvedTickets(0), unresolvedTickets(0), resolvedTickets(2)))
    }

    "return nothing when a tickets call fails" in new Setup {
      val email = LaxEmailAddress("bob@example.com")
      when(mockApiPlatformDeskproConnector.getTicketsForUser(eqTo(email), eqTo(None), *)).thenReturn(successful(List.empty))
      when(mockApiPlatformDeskproConnector.getTicketsForUser(eqTo(email), eqTo(Some("resolved")), *)).thenReturn(failed(new RuntimeException("Deskpro unavailable")))

      val result = await(dashboardService.fetchTicketsForUser(email))

      result shouldBe None
    }
  }

  "fetchByUserId" should {
    "return organisations for given user id" in new Setup {
      when(mockOrganisationConnector.fetchOrganisationsByUserId(*[UserId])(using *)).thenReturn(successful(List(organisation)))

      val result = await(dashboardService.fetchOrganisationsByUserId(userId))

      result shouldBe List(organisation)
    }
  }
}
