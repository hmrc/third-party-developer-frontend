/*
 * Copyright 2026 HM Revenue & Customs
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

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future

import com.github.tomakehurst.wiremock.client.WireMock.*
import org.mockito.Mockito
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import org.scalatestplus.play.guice.GuiceOneAppPerSuite

import play.api.inject.bind
import play.api.inject.guice.GuiceApplicationBuilder
import play.api.libs.json.Json
import play.api.{Application, Configuration, Mode}
import uk.gov.hmrc.http.HeaderCarrier
import uk.gov.hmrc.http.client.HttpClientV2
import uk.gov.hmrc.mongo.play.PlayMongoModule

import uk.gov.hmrc.apiplatform.modules.apis.domain.models.ServiceName
import uk.gov.hmrc.apiplatform.modules.common.domain.models.LaxEmailAddress.StringSyntax.toLaxEmail
import uk.gov.hmrc.apiplatform.modules.common.domain.models.{ApiVersionNbr, ApplicationId, LaxEmailAddress, UserId}
import uk.gov.hmrc.thirdpartydeveloperfrontend.repositories.FlowRepository

class ServiceNowConnectorIntegrationSpec extends BaseConnectorIntegrationSpec with GuiceOneAppPerSuite {

  private val stubConfig = Configuration(
    "service-now.baseUrl"      -> s"http://localhost:$stubPort",
    "service-now.clientId"     -> "client-id",
    "service-now.clientSecret" -> "client-secret",
    "service-now.username"     -> "username",
    "service-now.password"     -> "password"
  )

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

    val connector = app.injector.instanceOf[ServiceNowConnector]
  }

  val testCredRequest = ServiceNowConnector.CredRequest(
    applicationId = ApplicationId.random,
    applicationName = "Test App",
    subordinateAppId = None,
    subscriptions = List(ServiceNowConnector.SNSubscriptions(ServiceName("test-service"), ApiVersionNbr("1.0"))),
    requesterEmail = "test@example.com".toLaxEmail,
    requesterFirstName = "Test",
    requesterSurname = "User",
    requesterUserId = UserId.random
  )

  "createCredRequest" should {

    "return the status code when the authentication and the request are successful" in new Setup {
      // Stub for authentication
      stubFor(post(urlEqualTo("/oauth_token.do"))
        .withRequestBody(containing("grant_type=password"))
        .willReturn(ok("""{"access_token": "mock-token"}""")))

      // Stub for the credential request
      stubFor(post(urlEqualTo("/api/x_ukrc_esi/external_software_integration/CreateCase"))
        .withHeader("authorization", equalTo("bearer mock-token"))
        .willReturn(created()))

      val result = await(connector.createCredRequest(testCredRequest))

      result.value shouldBe 201
      verify(postRequestedFor(urlEqualTo("/oauth_token.do")))
      verify(postRequestedFor(urlEqualTo("/api/x_ukrc_esi/external_software_integration/CreateCase")))
    }

    "don't call when authentication fails" in new Setup {
      // Stub for authentication failure
      stubFor(post(urlEqualTo("/oauth_token.do"))
        .willReturn(unauthorized()))

      val result = await(connector.createCredRequest(testCredRequest))
      result shouldBe None
      verify(postRequestedFor(urlEqualTo("/oauth_token.do")))
      verify(0, postRequestedFor(urlEqualTo("/api/x_ukrc_esi/external_software_integration/CreateCase")))
    }

    "fail when authentication is successful but the credential request fails" in new Setup {
      // Stub for authentication success
      stubFor(post(urlEqualTo("/oauth_token.do"))
        .willReturn(ok("""{"access_token": "mock-token"}""")))

      // Stub for the credential request failure
      stubFor(post(urlEqualTo("/api/x_ukrc_esi/external_software_integration/CreateCase"))
        .willReturn(serverError()))

      val result = await(connector.createCredRequest(testCredRequest))
    }
  }
}
