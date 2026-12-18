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

package uk.gov.hmrc.apiplatform.modules.uplift.services

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future.successful

import uk.gov.hmrc.http.HeaderCarrier

import uk.gov.hmrc.apiplatform.modules.apis.domain.models.*
import uk.gov.hmrc.apiplatform.modules.applications.access.domain.models.SellResellOrDistribute
import uk.gov.hmrc.apiplatform.modules.applications.common.domain.models.FullName
import uk.gov.hmrc.apiplatform.modules.applications.submissions.domain.models.*
import uk.gov.hmrc.apiplatform.modules.commands.applications.domain.models.ApplicationCommands
import uk.gov.hmrc.apiplatform.modules.common.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.domain.models.LaxEmailAddress.StringSyntax.toLaxEmail
import uk.gov.hmrc.apiplatform.modules.common.utils.FixedClock
import uk.gov.hmrc.apiplatform.modules.submissions.SubmissionsTestData
import uk.gov.hmrc.apiplatform.modules.submissions.connectors.ThirdPartyApplicationSubmissionsConnector
import uk.gov.hmrc.apiplatform.modules.tpd.session.domain.models.{LoggedInState, UserSession, UserSessionId}
import uk.gov.hmrc.apiplatform.modules.tpd.test.builders.UserBuilder
import uk.gov.hmrc.apiplatform.modules.tpd.test.data.SampleUserSession
import uk.gov.hmrc.apiplatform.modules.tpd.test.utils.LocalUserIdTracker
import uk.gov.hmrc.apiplatform.modules.uplift.domain.models.*
import uk.gov.hmrc.apiplatform.modules.uplift.services.mocks.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.builder.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.controllers.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.apidefinitions.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.connectors.{ApmConnectorCommandModuleMockModule, ApmConnectorMockModule}
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.service.SessionServiceMock
import uk.gov.hmrc.thirdpartydeveloperfrontend.utils.AsyncHmrcSpec

class UpliftJourneyServiceSpec
    extends AsyncHmrcSpec
    with SampleUserSession
    with SampleApplication
    with SubmissionsTestData
    with SubscriptionTestSugar
    with SubscriptionTestHelper
    with SubscriptionsBuilder
    with UserBuilder
    with LocalUserIdTracker {

  trait Setup
      extends ApmConnectorMockModule
      with ApmConnectorCommandModuleMockModule
      with GetProductionCredentialsFlowServiceMockModule
      with SessionServiceMock
      with FixedClock {

    val sandboxAppId = ApplicationId.random

    given hc: HeaderCarrier = HeaderCarrier()

    val mockSubmissionsConnector: ThirdPartyApplicationSubmissionsConnector = mock[ThirdPartyApplicationSubmissionsConnector]

    val underTest = new UpliftJourneyService(
      GPCFlowServiceMock.aMock,
      ApmConnectorMock.aMock,
      mockSubmissionsConnector,
      clock
    )

    val appName: String = "app"
    val apiVersion      = ApiVersionNbr("version")

    val developer = buildTrackedUser()
    val sessionId = UserSessionId.random
    val session   = UserSession(sessionId, LoggedInState.LoggedIn, developer)

    val apiIdentifier1 = ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0"))
    val apiIdentifier2 = ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0"))
    val apiIdentifier3 = ApiIdentifier(ApiContext("test-api-context-3"), ApiVersionNbr("1.0"))
    val apiIdentifier4 = ApiIdentifier(ApiContext("test-api-context-4"), ApiVersionNbr("1.0"))

    val emptyFields = emptySubscriptionFieldsWrapper(appId, clientId, apiIdentifier1.context, apiIdentifier1.versionNbr)

    val testAPISubscriptionStatus1 = APISubscriptionStatus(
      "test-api-1",
      ServiceName("api-example-microservice"),
      apiIdentifier1.context,
      ApiVersion(apiIdentifier1.versionNbr, ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val testAPISubscriptionStatus2 = APISubscriptionStatus(
      "test-api-2",
      ServiceName("api-example-microservice"),
      apiIdentifier2.context,
      ApiVersion(apiIdentifier2.versionNbr, ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val testAPISubscriptionStatus3 = APISubscriptionStatus(
      "test-api-3",
      ServiceName("api-example-microservice"),
      ApiContext("test-api-context-3"),
      ApiVersion(apiIdentifier3.versionNbr, ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val testAPISubscriptionStatus4 = APISubscriptionStatus(
      "test-api-4",
      ServiceName("api-example-microservice"),
      ApiContext("test-api-context-4"),
      ApiVersion(apiIdentifier4.versionNbr, ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val singleApi: List[ApiDefinition] = List(
      ApiDefinition(
        serviceName = ServiceName("test-api-context-1"),
        serviceBaseUrl = ApiDefinition.ServiceBaseUrl("http://serviceBaseUrl"),
        name = ApiDefinition.Name("test-api-context-1"),
        description = ApiDefinition.Description("Description"),
        context = ApiContext("test-api-context-1"),
        versions = Map(ApiVersionNbr("1.0") ->
          ApiVersion(ApiVersionNbr("1.0"), ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None)),
        isTestSupport = false,
        lastPublishedAt = None,
        categories = List(ApiCategory.Example)
      )
    )

    val multipleApis: List[ApiDefinition] = List(
      ApiDefinition(
        serviceName = ServiceName("test-api-context-1"),
        serviceBaseUrl = ApiDefinition.ServiceBaseUrl("http://serviceBaseUrl"),
        name = ApiDefinition.Name("test-api-context-1"),
        description = ApiDefinition.Description("Description"),
        context = ApiContext("test-api-context-1"),
        versions = Map(ApiVersionNbr("1.0") ->
          ApiVersion(ApiVersionNbr("1.0"), ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None)),
        isTestSupport = false,
        lastPublishedAt = None,
        categories = List(ApiCategory.Example)
      ),
      ApiDefinition(
        serviceName = ServiceName("test-api-context-2"),
        serviceBaseUrl = ApiDefinition.ServiceBaseUrl("http://serviceBaseUrl"),
        name = ApiDefinition.Name("test-api-context-2"),
        description = ApiDefinition.Description("Description"),
        context = ApiContext("test-api-context-2"),
        versions = Map(ApiVersionNbr("1.0") ->
          ApiVersion(ApiVersionNbr("1.0"), ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None)),
        isTestSupport = false,
        lastPublishedAt = None,
        categories = List(ApiCategory.Example)
      )
    )

    def toIdentifiers(apis: List[ApiDefinition]): Set[ApiIdentifier] =
      apis.flatMap {
        definition => definition.versions.keySet.map(version => ApiIdentifier(definition.context, version))
      }.toSet

    ApmConnectorMock.FetchAllApis.willReturn(singleApi)

    val aResponsibleIndividual      = ResponsibleIndividual(FullName("test full name"), "test email address".toLaxEmail)
    val sellResellOrDistribute      = SellResellOrDistribute("Yes")
    val doNotSellResellOrDistribute = SellResellOrDistribute("No")
    val aListOfSubscriptions        = ApiSubscriptions(toIdentifiers(multipleApis).map(id => id -> Subscribed(true)).toMap)
    val aSingleSubscriptions        = ApiSubscriptions(toIdentifiers(singleApi).map(id => id -> Subscribed(true)).toMap)
  }

  "confirmAndUplift" should {
    "return the new app id when everything is good" in new Setup {
      val productionAppId = ApplicationId.random
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, Some(sellResellOrDistribute), Some(aListOfSubscriptions)))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(Set(apiIdentifier1))
      ApmConnectorMock.UpliftApplicationV2.willReturn(productionAppId)

      private val result = await(underTest.confirmAndUplift(sandboxAppId, session))

      result.isRight shouldBe true
      result shouldBe Right(productionAppId)
    }

    "fail when missing sell resell..." in new Setup {
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, None))

      private val result = await(underTest.confirmAndUplift(sandboxAppId, session))

      result.left.value shouldBe "No sell or resell or distribute set"
    }

    "fail when missing subscriptions" in new Setup {
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, Some(sellResellOrDistribute), None))

      private val result = await(underTest.confirmAndUplift(sandboxAppId, session))

      result.left.value shouldBe "No subscriptions set"
    }

    "fail when no upliftable apis found" in new Setup {
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, Some(sellResellOrDistribute), Some(aListOfSubscriptions)))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(Set.empty[ApiIdentifier])

      private val result = await(underTest.confirmAndUplift(sandboxAppId, session))

      result.left.value shouldBe "No apis found to subscribe to"
    }
  }

  "changeApiSubscriptionsToMatchFlow" should {

    "show default API subscription choices as false when there are no APIs chosen in the flow" in new Setup {
      val apiIdentifiers: Set[ApiIdentifier]        = Set(
        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-3"), ApiVersionNbr("1.0")) // this API was not subscribed in the sandbox app
      )
      val selectedApis: List[APISubscriptionStatus] = List(
        testAPISubscriptionStatus1.copy(subscribed = false),
        testAPISubscriptionStatus2.copy(subscribed = true)
      )
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, None))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(apiIdentifiers)

      val result = await(underTest.changeApiSubscriptionsToMatchFlow(sandboxAppId, session, selectedApis))

      result shouldBe List(
        testAPISubscriptionStatus1.copy(subscribed = false),
        testAPISubscriptionStatus2.copy(subscribed = false)
      )
    }

    "show API subscription choices from the flow" in new Setup {
      val apiIdentifiers: Set[ApiIdentifier]        = Set(
        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-3"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-4"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-5"), ApiVersionNbr("1.0")) // this API was not subscribed in the sandbox app
      )
      val selectedApis: List[APISubscriptionStatus] = List(
        testAPISubscriptionStatus1.copy(subscribed = false),
        testAPISubscriptionStatus2.copy(subscribed = false),
        testAPISubscriptionStatus3.copy(subscribed = true),
        testAPISubscriptionStatus4.copy(subscribed = true)
      )
      val apisInFlow: ApiSubscriptions              = ApiSubscriptions(Map(
        apiIdentifier1 -> Subscribed(false),
        apiIdentifier2 -> Subscribed(true),
        apiIdentifier3 -> Subscribed(false),
        apiIdentifier4 -> Subscribed(true)
      ))
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, Some(apisInFlow)))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(apiIdentifiers)

      val result = await(underTest.changeApiSubscriptionsToMatchFlow(sandboxAppId, session, selectedApis))

      result shouldBe List(
        testAPISubscriptionStatus1.copy(subscribed = false),
        testAPISubscriptionStatus2.copy(subscribed = true),
        testAPISubscriptionStatus3.copy(subscribed = false),
        testAPISubscriptionStatus4.copy(subscribed = true)
      )
    }
  }

  "storeDefaultSubscriptionsInFlow" should {
    "default all API selections to false" in new Setup {
      val apiIdentifiers: Set[ApiIdentifier] = Set(
        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0"))
      )
      val apisInFlow: ApiSubscriptions       = ApiSubscriptions(Map(
        apiIdentifier1 -> Subscribed(false),
        apiIdentifier2 -> Subscribed(false)
      ))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(apiIdentifiers)
      GPCFlowServiceMock.StoreApiSubscriptions.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, Some(apisInFlow)))

      val result = await(underTest.storeDefaultSubscriptionsInFlow(sandboxAppId, session))

      result shouldBe apisInFlow
    }
  }

  "apiSubscriptionData" should {
    "returns the names of apis when flow has selected them ignoring any that are not upliftable" in new Setup {
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, Some(sellResellOrDistribute), Some(aListOfSubscriptions)))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(Set(apiIdentifier1, apiIdentifier2))

      private val result =
        await(underTest.apiSubscriptionData(sandboxAppId, session, List(testAPISubscriptionStatus1, testAPISubscriptionStatus2, testAPISubscriptionStatus3)))

      result match {
        case (names, flag) =>
          names.size shouldBe 2
          names.head shouldBe "test-api-1 - 1.0"
          flag shouldBe true
      }
    }

    "returns the name of selected api ignoring any that are not upliftable" in new Setup {
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, Some(sellResellOrDistribute), Some(aSingleSubscriptions)))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(Set(apiIdentifier1, apiIdentifier2))

      private val result =
        await(underTest.apiSubscriptionData(sandboxAppId, session, List(testAPISubscriptionStatus1, testAPISubscriptionStatus2, testAPISubscriptionStatus3)))

      result match {
        case (names, flag) =>
          names.size shouldBe 1
          names.head shouldBe "test-api-1 - 1.0"
          flag shouldBe true
      }
    }

    "returns the name of selected api and false when there is only one upliftable api" in new Setup {
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, Some(sellResellOrDistribute), Some(aSingleSubscriptions)))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(Set(apiIdentifier1))

      private val result =
        await(underTest.apiSubscriptionData(sandboxAppId, session, List(testAPISubscriptionStatus1, testAPISubscriptionStatus2, testAPISubscriptionStatus3)))

      result match {
        case (names, flag) =>
          names.size shouldBe 1
          names.head shouldBe "test-api-1 - 1.0"
          flag shouldBe false
      }
    }
  }

  "createNewSubmission" should {
    "return the new submission when everything is good" in new Setup {
      val productionAppId = ApplicationId.random
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, Some(sellResellOrDistribute), Some(aListOfSubscriptions)))
      when(mockSubmissionsConnector.createSubmission(*[ApplicationId], *[LaxEmailAddress])(using *)).thenReturn(successful(Some(aSubmission)))
      val cmd             = ApplicationCommands.ChangeApplicationSellResellOrDistribute(Actors.AppCollaborator(session.developer.email), instant, sellResellOrDistribute)
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccessFor(cmd)(sampleApp)

      private val result = await(underTest.createNewSubmission(productionAppId, sampleApp, session))

      result.isRight shouldBe true
      result shouldBe Right(aSubmission)
    }
  }
}
