/*
 * Copyright 2024 HM Revenue & Customs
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

package uk.gov.hmrc.thirdpartydeveloperfrontend.connectors

import java.time.Instant

import com.github.tomakehurst.wiremock.client.WireMock.*
import org.mockito.Mockito
import org.scalatestplus.play.guice.GuiceOneAppPerSuite

import play.api.inject.bind
import play.api.inject.guice.GuiceApplicationBuilder
import play.api.libs.json.Json
import play.api.{Application, Configuration, Mode}
import uk.gov.hmrc.http.{HeaderCarrier, UpstreamErrorResponse}
import uk.gov.hmrc.mongo.play.PlayMongoModule

import uk.gov.hmrc.apiplatform.modules.common.domain.models.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.ApiPlatformDeskproConnector.{UpdateProfileFailed, UpdateProfileSuccess}
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.{CreateTicketRequest, DeskproTicket}
import uk.gov.hmrc.thirdpartydeveloperfrontend.repositories.FlowRepository

class ApiPlatformDeskproConnectorIntegrationSpec extends BaseConnectorIntegrationSpec with GuiceOneAppPerSuite {
  private val stubConfig = Configuration("microservice.services.api-platform-deskpro.port" -> stubPort)

  override def fakeApplication(): Application =
    GuiceApplicationBuilder()
      .configure(stubConfig)
      .overrides(bind[ConnectorMetrics].to[NoopConnectorMetrics])
      .disable[PlayMongoModule]
      .overrides(bind[FlowRepository].toInstance(Mockito.mock(classOf[FlowRepository])))
      .in(Mode.Test)
      .build()

  trait Setup {
    given hc: HeaderCarrier = HeaderCarrier()

    val connector = app.injector.instanceOf[ApiPlatformDeskproConnector]
  }

  "api" should {
    "be api-platform-deskpro" in new Setup {
      connector.api shouldEqual API("api-platform-deskpro")
    }
  }

  "ApiPlatformDeskproConnector" when {

    "Updating person name" should {

      val email   = LaxEmailAddress("user@domain.com")
      val name    = "Bob Fleming"
      val request = ApiPlatformDeskproConnector.UpdatePersonRequest(email, name)

      val expectedBody = Json.toJson(request).toString()

      "Return UpdateProfileSuccess when DeskPro returns Ok (200)" in new Setup {
        stubFor(
          put(urlEqualTo("/person")).willReturn(
            aResponse()
              .withStatus(200)
              .withHeader("Content-Type", "application/json")
          )
        )

        await(connector.updatePersonName(email, name, hc)) shouldBe UpdateProfileSuccess
        verify(1, putRequestedFor(urlEqualTo("/person")).withRequestBody(equalTo(expectedBody)))
      }

      "Return UpdateProfileFailed for an 500 response" in new Setup {
        stubFor(put(urlEqualTo("/person")).willReturn(aResponse().withStatus(500)))

        await(connector.updatePersonName(email, name, hc)) shouldBe UpdateProfileFailed
        verify(1, putRequestedFor(urlEqualTo("/person")).withRequestBody(equalTo(expectedBody)))
      }

      "Return UpdateProfileFailed for an 404 response" in new Setup {
        stubFor(put(urlEqualTo("/person")).willReturn(aResponse().withStatus(404)))

        await(connector.updatePersonName(email, name, hc)) shouldBe UpdateProfileFailed
        verify(1, putRequestedFor(urlEqualTo("/person")).withRequestBody(equalTo(expectedBody)))
      }

      "Return UpdateProfileFailed for an 401 response" in new Setup {
        stubFor(put(urlEqualTo("/person")).willReturn(aResponse().withStatus(401)))

        await(connector.updatePersonName(email, name, hc)) shouldBe UpdateProfileFailed
        verify(1, putRequestedFor(urlEqualTo("/person")).withRequestBody(equalTo(expectedBody)))
      }
    }

    "Get tickets for user" should {
      val email        = LaxEmailAddress("bob@example.com")
      val status       = Some("resolved")
      val expectedBody = Json.toJson(ApiPlatformDeskproConnector.GetTicketsByEmailRequest(email, status)).toString()

      "Return the tickets when DeskPro returns Ok (200)" in new Setup {
        val ticket1CreatedDate     = Instant.parse("2025-05-01T08:02:02Z")
        val ticket1DateLastUpdated = Instant.parse("2025-05-20T07:24:41Z")
        val ticket2CreatedDate     = Instant.parse("2024-09-17T08:11:10Z")
        val ticket2DateLastUpdated = Instant.parse("2024-11-20T07:27:46Z")
        val expectedTicket1        = DeskproTicket(
          3432,
          "SDST-2025XON927",
          61,
          email,
          "resolved",
          ticket1CreatedDate,
          ticket1DateLastUpdated,
          Some(ticket1DateLastUpdated),
          "HMRC Developer Hub: Support Enquiry",
          List.empty
        )
        val expectedTicket2        = DeskproTicket(
          1041,
          "SDST-2024LTN085",
          61,
          email,
          "resolved",
          ticket2CreatedDate,
          ticket2DateLastUpdated,
          Some(ticket2DateLastUpdated),
          "HMRC Developer Hub: Support Enquiry",
          List.empty
        )
        stubFor(
          post(urlEqualTo("/ticket/query")).willReturn(
            aResponse()
              .withStatus(200)
              .withBody(Json.toJson(List(expectedTicket1, expectedTicket2)).toString())
              .withHeader("Content-Type", "application/json")
          )
        )

        await(connector.getTicketsForUser(email, status, hc)) shouldBe List(expectedTicket1, expectedTicket2)
        verify(1, postRequestedFor(urlEqualTo("/ticket/query")).withRequestBody(equalTo(expectedBody)))
      }

      "Fail when DeskPro returns an error" in new Setup {
        stubFor(
          post(urlEqualTo("/ticket/query"))
            .willReturn(
              aResponse()
                .withStatus(500)
            )
        )

        intercept[UpstreamErrorResponse] {
          await(connector.getTicketsForUser(email, status, hc))
        }.statusCode shouldBe 500
      }
    }

    "Create a ticket" should {

      val email = "user@domain.com"
      val name  = "Bob Fleming"
      val ref   = "reference01"

      val request = CreateTicketRequest(
        name,
        email,
        "subject",
        "message",
        Some("apiName"),
        Some("applicationId"),
        Some("organisation"),
        Some("supportReason"),
        Some("reasonKey"),
        Some("teamMemberEmail@domain.com")
      )

      val expectedBody = Json.toJson(request).toString()

      "Return ticket ref when DeskPro returns Ok (200)" in new Setup {
        stubFor(
          post(urlEqualTo("/ticket")).willReturn(
            aResponse()
              .withStatus(200)
              .withBody(Json.parse(s"""{"ref":"$ref"}""").toString)
              .withHeader("Content-Type", "application/json")
          )
        )

        await(connector.createTicket(request, hc)) shouldBe Some(ref)
        verify(1, postRequestedFor(urlEqualTo("/ticket")).withRequestBody(equalTo(expectedBody)))
      }

      "Fail when DeskPro returns an error" in new Setup {
        stubFor(
          post(urlEqualTo("/ticket"))
            .willReturn(
              aResponse()
                .withStatus(500)
            )
        )

        intercept[UpstreamErrorResponse] {
          await(connector.createTicket(request, hc))
        }.statusCode shouldBe 500
      }
    }
  }
}
