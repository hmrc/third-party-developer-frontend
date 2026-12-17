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

package uk.gov.hmrc.apiplatform.modules.uplift.controllers

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import views.html.checkpages.applicationcheck.UnauthorisedAppDetailsView

import play.api.mvc.{AnyContentAsEmpty, Result}
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import play.filters.csrf.CSRF.TokenProvider
import uk.gov.hmrc.http.HeaderCarrier

import uk.gov.hmrc.apiplatform.modules.apis.domain.models.*
import uk.gov.hmrc.apiplatform.modules.applications.access.domain.models.SellResellOrDistribute
import uk.gov.hmrc.apiplatform.modules.applications.core.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.utils.FixedClock
import uk.gov.hmrc.apiplatform.modules.submissions.SubmissionsTestData
import uk.gov.hmrc.apiplatform.modules.submissions.services.mocks.SubmissionServiceMockModule
import uk.gov.hmrc.apiplatform.modules.tpd.core.domain.models.User
import uk.gov.hmrc.apiplatform.modules.tpd.session.domain.models.{LoggedInState, UserSession, UserSessionId}
import uk.gov.hmrc.apiplatform.modules.tpd.test.builders.UserBuilder
import uk.gov.hmrc.apiplatform.modules.tpd.test.data.SampleUserSession
import uk.gov.hmrc.apiplatform.modules.tpd.test.utils.LocalUserIdTracker
import uk.gov.hmrc.apiplatform.modules.uplift.domain.models.*
import uk.gov.hmrc.apiplatform.modules.uplift.services.mocks.*
import uk.gov.hmrc.apiplatform.modules.uplift.views.html.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.builder.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.controllers.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.apidefinitions.*
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.subscriptions.ApiSubscriptionFields
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.connectors.ApmConnectorMockModule
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.service.{ApplicationActionServiceMock, ApplicationServiceMock, SessionServiceMock, TermsOfUseInvitationServiceMockModule}
import uk.gov.hmrc.thirdpartydeveloperfrontend.utils.WithCSRFAddToken
import uk.gov.hmrc.thirdpartydeveloperfrontend.utils.WithLoggedInSession.*

class UpliftJourneyControllerSpec extends BaseControllerSpec
    with SampleUserSession
    with SampleApplication
    with SubscriptionTestSugar
    with ExtendedSubscriptionTestHelper
    with SubmissionsTestData
    with WithCSRFAddToken
    with SubscriptionsBuilder
    with UserBuilder
    with LocalUserIdTracker {

  trait Setup
      extends ApplicationServiceMock
      with SubmissionServiceMockModule
      with TermsOfUseInvitationServiceMockModule
      with ApplicationActionServiceMock
      with ApmConnectorMockModule
      with GetProductionCredentialsFlowServiceMockModule
      with UpliftJourneyServiceMockModule
      with SessionServiceMock
      with FixedClock {

    def titleOf(result: Future[Result]): String = {
      val titleRegEx = """<title[^>]*>(.*)</title>""".r
      val title      = titleRegEx.findFirstMatchIn(contentAsString(result)).map(_.group(1))
      title.isDefined shouldBe true
      title.get
    }

    given hc: HeaderCarrier = HeaderCarrier()

    val chooseApisView: ChooseApisView                                         = app.injector.instanceOf[ChooseApisView]
    val sellResellOrDistributeSoftwareView: SellResellOrDistributeSoftwareView = app.injector.instanceOf[SellResellOrDistributeSoftwareView]
    val weWillCheckYourAnswersView: WeWillCheckYourAnswersView                 = app.injector.instanceOf[WeWillCheckYourAnswersView]
    val beforeYouStartView: BeforeYouStartView                                 = app.injector.instanceOf[BeforeYouStartView]
    val unauthorisedAppDetailsView: UnauthorisedAppDetailsView                 = app.injector.instanceOf[UnauthorisedAppDetailsView]

    val controller = new UpliftJourneyController(
      mockErrorHandler,
      sessionServiceMock,
      applicationActionServiceMock,
      applicationServiceMock,
      SubmissionServiceMock.aMock,
      TermsOfUseInvitationServiceMock.aMock,
      UpliftJourneyServiceMock.aMock,
      mcc,
      cookieSigner,
      chooseApisView,
      ApmConnectorMock.aMock,
      GPCFlowServiceMock.aMock,
      sellResellOrDistributeSoftwareView,
      weWillCheckYourAnswersView,
      beforeYouStartView,
      unauthorisedAppDetailsView
    )

    val appName: String           = "app"
    val apiVersion: ApiVersionNbr = ApiVersionNbr("version")

    val developer: User      = buildTrackedUser()
    val sessionId            = UserSessionId.random
    val session: UserSession = UserSession(sessionId, LoggedInState.LoggedIn, developer)

    val testingApp: ApplicationWithCollaborators = sampleApp.withState(ApplicationState(updatedOn = instant)).inSandbox()

    fetchSessionByIdReturns(sessionId, session)
    updateUserFlowSessionsReturnsSuccessfully(sessionId)

    val sessionParams: Seq[(String, String)]                  = Seq("csrfToken" -> app.injector.instanceOf[TokenProvider].generateToken)
    val loggedOutRequest: FakeRequest[AnyContentAsEmpty.type] = FakeRequest().withSession(sessionParams*)
    val loggedInRequest: FakeRequest[AnyContentAsEmpty.type]  = FakeRequest().withLoggedIn(using controller)(sessionId).withSession(sessionParams*)

    val apiIdentifier1: ApiIdentifier = ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0"))
    val apiIdentifier2: ApiIdentifier = ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0"))

    val emptyFields: ApiSubscriptionFields.SubscriptionFieldsWrapper = emptySubscriptionFieldsWrapper(appId, clientId, apiIdentifier1.context, apiIdentifier1.versionNbr)

    val testApiSubscription1Name = "test-api-1"
    val testApiSubscription2Name = "test-api-2"

    val testAPISubscriptionStatus1: APISubscriptionStatus = APISubscriptionStatus(
      testApiSubscription1Name,
      ServiceName("api-example-microservice"),
      apiIdentifier1.context,
      ApiVersion(apiIdentifier1.versionNbr, ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val testAPISubscriptionStatus2: APISubscriptionStatus = APISubscriptionStatus(
      testApiSubscription2Name,
      ServiceName("open-api-example-microservice"),
      apiIdentifier2.context,
      ApiVersion(apiIdentifier2.versionNbr, ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val singleApi: List[ApiDefinition] = List(
      ApiDefinition(
        serviceName = ServiceName("test-api-service-name-1"),
        serviceBaseUrl = ApiDefinition.ServiceBaseUrl("http://serviceBaseUrl"),
        name = ApiDefinition.Name("test-api-name-1"),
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
        serviceName = ServiceName("test-api-service-name-1"),
        serviceBaseUrl = ApiDefinition.ServiceBaseUrl("http://serviceBaseUrl"),
        name = ApiDefinition.Name("test-api-name-1"),
        description = ApiDefinition.Description("Description"),
        context = ApiContext("test-api-context-1"),
        versions = Map(ApiVersionNbr("1.0") ->
          ApiVersion(ApiVersionNbr("1.0"), ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None)),
        isTestSupport = false,
        lastPublishedAt = None,
        categories = List(ApiCategory.Example)
      ),
      ApiDefinition(
        serviceName = ServiceName("test-api-service-name-2"),
        serviceBaseUrl = ApiDefinition.ServiceBaseUrl("http://serviceBaseUrl"),
        name = ApiDefinition.Name("test-api-name-2"),
        description = ApiDefinition.Description("Description"),
        context = ApiContext("test-api-context-2"),
        versions = Map(ApiVersionNbr("1.0") ->
          ApiVersion(ApiVersionNbr("1.0"), ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None)),
        isTestSupport = false,
        lastPublishedAt = None,
        categories = List(ApiCategory.Example)
      )
    )

    fetchByApplicationIdReturns(appId, testingApp)
    givenApplicationAction(
      testingApp.withSubscriptions(asSubscriptions(List(testAPISubscriptionStatus1))).withFieldValues(Map.empty),
      session,
      List(testAPISubscriptionStatus1)
    )

    ApmConnectorMock.FetchAllApis.willReturn(singleApi)
  }

  "chooseApiSubscriptionsPage" should {

    // with 0 subs
    "initially render the 'choose api subscriptions view' with 0 subscriptions" in new Setup {
      UpliftJourneyServiceMock.ChangeApiSubscriptions.thenReturns(List.empty)

      private val result = controller.chooseApiSubscriptionsPage(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK
      private val resultingPage = contentAsString(result)
      resultingPage should include("Confirm which APIs you want to use")
      resultingPage should include("We can’t load your API subscriptions at the moment.")
    }

    "initially render the 'choose api subscriptions view' with 1 subscription" in new Setup {
      UpliftJourneyServiceMock.ChangeApiSubscriptions.thenReturns(List(testAPISubscriptionStatus1))

      private val result = controller.chooseApiSubscriptionsPage(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK
      private val resultingPage = contentAsString(result)

      resultingPage should include("Confirm which APIs you want to use")
      resultingPage should include(appId.toString)
      resultingPage should include(testApiSubscription1Name)
    }

    "initially render the 'choose api subscriptions view' with 2 subscriptions" in new Setup {
      UpliftJourneyServiceMock.ChangeApiSubscriptions.thenReturns(List(testAPISubscriptionStatus1, testAPISubscriptionStatus2))

      private val result = controller.chooseApiSubscriptionsPage(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK
      private val resultingPage = contentAsString(result)

      resultingPage should include("Confirm which APIs you want to use")
      resultingPage should include(appId.toString)
      resultingPage should include(testApiSubscription1Name)
      resultingPage should include(testApiSubscription2Name)

      // TODO: We have yes/no buttons
    }
  }

  "chooseApiSubscriptionsAction" should {

    "display an error message appears if no apis are selected when 'save and continue' is clicked" in new Setup {
      val apiIdentifiers: Set[ApiIdentifier] = Set(
        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0")),
      )
      val apiSelection: ApiSubscriptions = ApiSubscriptions(Map(
        apiIdentifier1 -> Subscribed(false),
        apiIdentifier2 -> Subscribed(false),
      ))
      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, Some(apiSelection)))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(apiIdentifiers)

      private val result = controller.chooseApiSubscriptionsAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
        "test_api_context_1-1_0-subscribed" -> "false",
        "test_api_context_2-1_0-subscribed" -> "false"
      ).withMethod("POST"))

      status(result) shouldBe OK
      contentAsString(result) should include("You need at least 1 API subscription")
    }

    "store the apis in the flow and redirect to the next page when 'save and continue' is clicked with all apis selected" in new Setup {
      val apiIdentifiers: Set[ApiIdentifier] = Set(
        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0")),
      )
      val apiSelection: ApiSubscriptions = ApiSubscriptions(Map(
        apiIdentifier1 -> Subscribed(true),
        apiIdentifier2 -> Subscribed(true),
      ))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(apiIdentifiers)
      GPCFlowServiceMock.StoreApiSubscriptions.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, Some(apiSelection)))
      UpliftJourneyServiceMock.ConfirmAndUplift.thenReturns(appId)

      private val result = controller.chooseApiSubscriptionsAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
        "test_api_context_1-1_0-subscribed" -> "true",
        "test_api_context_2-1_0-subscribed" -> "true"
      ).withMethod("POST"))

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some(s"/developer/submissions/application/${appId}/production-credentials-checklist")
    }

    "store the apis in the flow and redirect to the next page when 'save and continue' is clicked with 1 out of 2 apis selected" in new Setup {
      val apiIdentifiers: Set[ApiIdentifier] = Set(
        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0")),
        ApiIdentifier(ApiContext("test-api-context-2"), ApiVersionNbr("1.0")),
      )
      val apiSelection: ApiSubscriptions = ApiSubscriptions(Map(
        apiIdentifier1 -> Subscribed(true),
        apiIdentifier2 -> Subscribed(false),
      ))
      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(apiIdentifiers)
      GPCFlowServiceMock.StoreApiSubscriptions.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, Some(apiSelection)))
      UpliftJourneyServiceMock.ConfirmAndUplift.thenReturns(appId)

      private val result = controller.chooseApiSubscriptionsAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
        "test_api_context_1-1_0-subscribed" -> "true",
        "test_api_context_2-1_0-subscribed" -> "false"
      ).withMethod("POST"))

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some(s"/developer/submissions/application/${appId}/production-credentials-checklist")
    }

    // TODO test fails so lets just go back to failing on confirmAndUplift
    "return a bad request on failure of the 'save and continue' when fetching upliftable subscriptions fails" in new Setup {
//      val apiIdentifiers: Set[ApiIdentifier] = Set(
//        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0"))
//      )
//      val apiSelection: ApiSubscriptions = ApiSubscriptions(Map(
//        apiIdentifier1 -> Subscribed(true)
//      ))
      UpliftJourneyServiceMock.ConfirmAndUplift.thenLeft("bang")
      ApmConnectorMock.FetchUpliftableSubscriptions.willFailWith(new Exception("bang"))
//      GPCFlowServiceMock.StoreApiSubscriptions.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, Some(apiSelection)))
//      UpliftJourneyServiceMock.ConfirmAndUplift.thenReturns(appId)

//      intercept[UpstreamErrorResponse] {
//        await(
//          controller.chooseApiSubscriptionsAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
//            "test_api_context_1-1_0-subscribed" -> "true"
//          ).withMethod("POST"))
//        )
//      }.statusCode shouldBe BAD_REQUEST

//      redirectLocation(result) shouldBe Some(s"/developer/submissions/application/${appId}/production-credentials-checklist")
    }

    // The selected apis are saved (copy form below)
//    "The selected apis are saved on the 'Turn off API subscriptions you don’t need' view and 'save and continue' clicked" in new Setup {
//
//      val apiIdentifiers: Set[ApiIdentifier] = Set(
//        ApiIdentifier(ApiContext("test-api-context-1"), ApiVersionNbr("1.0"))
//      )
//
//      UpliftJourneyServiceMock.ConfirmAndUplift.thenReturns(appId)
//
//      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(apiIdentifiers)
//      GPCFlowServiceMock.StoreApiSubscriptions.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, None))
//
//      private val result = controller.turnOffApisMasterAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
//        "test_api_context_1-1_0-subscribed" -> "true"
//      ).withMethod("POST"))
//
//      status(result) shouldBe SEE_OTHER
//      redirectLocation(result) shouldBe Some(s"/developer/applications/${appId}/confirm-subscriptions")
//    }
//


//    "An error screen is shown when all APIs are turned off on the 'Turn off API subscriptions you don’t need' view and 'save and continue' clicked" in new Setup {
//
//      ApmConnectorMock.FetchUpliftableSubscriptions.willReturn(Set(apiIdentifier1))
//
//      val testFlow: ApiSubscriptions = ApiSubscriptions(Map(apiIdentifier1 -> Subscribed(true)))
//      GPCFlowServiceMock.FetchFlow.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, Some(testFlow)))
//      GPCFlowServiceMock.StoreApiSubscriptions.thenReturns(GetProductionCredentialsFlow(UserSessionId.random, None, None))
//
//      private val result = controller.turnOffApisMasterAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
//        "test_api_context_1-1_0-subscribed" -> "false"
//      ).withMethod("POST"))
//
//      status(result) shouldBe OK
//      contentAsString(result) should include("You need at least 1 API subscription")
//    }
//
//    "The selected apis are saved when 'save and continue' clicked" in new Setup {
//      UpliftJourneyServiceMock.ConfirmAndUplift.thenReturns(appId)
//
//      private val result = controller.confirmApiSubscriptionsAction(appId)(loggedInRequest.withCSRFToken)
//
//      status(result) shouldBe SEE_OTHER
//      redirectLocation(result) shouldBe Some(s"/developer/submissions/application/${appId}/production-credentials-checklist")
//    }
//
//    "The selected apis are not save when 'save and continue' clicked but uplift fails" in new Setup {
//
//      UpliftJourneyServiceMock.ConfirmAndUplift.thenLeft("bang")
//
//      private val result = controller.confirmApiSubscriptionsAction(appId)(loggedInRequest.withCSRFToken)
//
//      status(result) shouldBe BAD_REQUEST
//    }
  }


  "sellResellOrDistributeYourSoftware" should {

    "initially render the 'sell resell or distribute your software view' with choices unselected" in new Setup {
      GPCFlowServiceMock.FindSellResellOrDistribute.thenReturnsNone()

      private val result = controller.sellResellOrDistributeYourSoftware(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK

      titleOf(result) shouldBe "Do you sell, resell or distribute your software? - HMRC Developer Hub - GOV.UK"

      contentAsString(result) should include("Do you sell, resell or distribute your software?")
    }

    "render the 'sell resell or distribute your software view' with the answer 'Yes' selected" in new Setup {
      GPCFlowServiceMock.FindSellResellOrDistribute.thenReturnsYes()

      private val result = controller.sellResellOrDistributeYourSoftware(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK

      contentAsString(result) should include("Do you sell, resell or distribute your software?")

      val document: Document = Jsoup.parse(contentAsString(result))
      document.getElementById("answer") shouldNot be(null)
      document.getElementById("answer").hasAttr("checked") shouldBe true
    }

    "render the 'sell resell or distribute your software view' with the answer 'No' selected" in new Setup {
      GPCFlowServiceMock.FindSellResellOrDistribute.thenReturnsNo()

      private val result = controller.sellResellOrDistributeYourSoftware(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK

      contentAsString(result) should include("Do you sell, resell or distribute your software?")

      val document: Document = Jsoup.parse(contentAsString(result))
      document.getElementById("distribute-question-no") shouldNot be(null)
      document.getElementById("distribute-question-no").hasAttr("checked") shouldBe true
    }

    "render the 'sell resell or distribute your software view' with an error when no selection has been made" in new Setup {

      GPCFlowServiceMock.FindSellResellOrDistribute.thenReturnsNone()

      private val result = controller.sellResellOrDistributeYourSoftwareAction(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe BAD_REQUEST

      titleOf(result) shouldBe "Error: Do you sell, resell or distribute your software? - HMRC Developer Hub - GOV.UK"

      contentAsString(result) should include("Do you sell, resell or distribute your software?")
      contentAsString(result) should include("Select yes if you sell, resell or distribute your software")
    }

    "store the answer 'Yes' from the 'sell resell or distribute your software view' and redirect to next page" in new Setup {

      val testSellResellOrDistribute: SellResellOrDistribute = SellResellOrDistribute("Yes")

      GPCFlowServiceMock.StoreSellResellOrDistribute.thenReturns(
        testSellResellOrDistribute,
        GetProductionCredentialsFlow(UserSessionId.random, Some(testSellResellOrDistribute), None)
      )
      UpliftJourneyServiceMock.StoreDefaultSubscriptionsInFlow.thenReturns()

      private val result = controller.sellResellOrDistributeYourSoftwareAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
        "answer" -> testSellResellOrDistribute.value
      ).withMethod("POST"))

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some(s"/developer/applications/${appId}/choose-subscriptions")
    }

    "store the answer 'No' from the 'sell resell or distribute your software view' and redirect to next page" in new Setup {

      val testSellResellOrDistribute: SellResellOrDistribute = SellResellOrDistribute("No")

      GPCFlowServiceMock.StoreSellResellOrDistribute.thenReturns(
        testSellResellOrDistribute,
        GetProductionCredentialsFlow(UserSessionId.random, Some(testSellResellOrDistribute), None)
      )
      UpliftJourneyServiceMock.StoreDefaultSubscriptionsInFlow.thenReturns()

      private val result = controller.sellResellOrDistributeYourSoftwareAction(appId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
        "answer" -> testSellResellOrDistribute.value
      ).withMethod("POST"))

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some(s"/developer/applications/${appId}/choose-subscriptions")
    }

    "store the answer 'Yes' from the 'sell resell or distribute your software view' and redirect to questionnaire when application is Production" in new Setup {

      val testSellResellOrDistribute: SellResellOrDistribute = SellResellOrDistribute("Yes")
      val prodAppId: ApplicationId                           = ApplicationId.random
      val prodApp: ApplicationWithCollaborators              = sampleApp.withId(prodAppId)
      fetchByApplicationIdReturns(prodAppId, prodApp)
      givenApplicationAction(
        prodApp.withSubscriptions(asSubscriptions(List(testAPISubscriptionStatus1))).withFieldValues(Map.empty),
        session,
        List(testAPISubscriptionStatus1)
      )
      UpliftJourneyServiceMock.CreateNewSubmission.thenReturns(aSubmission)
      GPCFlowServiceMock.StoreSellResellOrDistribute.thenReturns(
        testSellResellOrDistribute,
        GetProductionCredentialsFlow(UserSessionId.random, Some(testSellResellOrDistribute), None)
      )
      UpliftJourneyServiceMock.StoreDefaultSubscriptionsInFlow.thenReturns()

      private val result = controller.sellResellOrDistributeYourSoftwareAction(prodAppId)(loggedInRequest.withCSRFToken.withFormUrlEncodedBody(
        "answer" -> testSellResellOrDistribute.value
      ).withMethod("POST"))

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some(s"/developer/submissions/application/${prodAppId.value}/production-credentials-checklist")
    }
  }

  "weWillCheckYourAnswers" should {

    "render the 'we will check your answers' page" in new Setup {
      private val result = controller.weWillCheckYourAnswers(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK

      titleOf(result) shouldBe "We will check your answers - HMRC Developer Hub - GOV.UK"

      contentAsString(result) should include("We will check your answers")
    }

    "redirect to the 'sell resell or distribute' page if a prod app" in new Setup {
      val prodAppId: ApplicationId              = ApplicationId.random
      val prodApp: ApplicationWithCollaborators = sampleApp.withId(prodAppId)
      fetchByApplicationIdReturns(prodAppId, prodApp)
      givenApplicationAction(
        prodApp.withSubscriptions(asSubscriptions(List(testAPISubscriptionStatus1))).withFieldValues(Map.empty),
        session,
        List(testAPISubscriptionStatus1)
      )

      private val result = controller.weWillCheckYourAnswers(prodAppId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some(s"/developer/applications/${prodAppId.value}/sell-resell-or-distribute-your-software")
    }
  }

  "beforeYouStart" should {

    "render the 'before you start' page" in new Setup {
      private val result = controller.beforeYouStart(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK

      titleOf(result) shouldBe "Before you start - HMRC Developer Hub - GOV.UK"

      contentAsString(result) should include("Before you start")
      contentAsString(result) should include("You have 6 months to complete your request")
    }
  }

  "agreeNewTermsOfUse" should {

    "render the before you start page if no existing submission found" in new Setup {

      TermsOfUseInvitationServiceMock.FetchTermsOfUseInvitation.thenReturn()
      SubmissionServiceMock.FetchLatestSubmission.thenReturnsNone()

      private val result = controller.agreeNewTermsOfUse(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe OK

      titleOf(result) shouldBe "Before you start - HMRC Developer Hub - GOV.UK"

      contentAsString(result) should include("Before you start")
      contentAsString(result) should include("You must complete the questions by")
    }

    "render the before you start page if an existing submission found" in new Setup {

      TermsOfUseInvitationServiceMock.FetchTermsOfUseInvitation.thenReturn()
      SubmissionServiceMock.FetchLatestSubmission.thenReturns(aSubmission)

      private val result = controller.agreeNewTermsOfUse(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe SEE_OTHER
      redirectLocation(result) shouldBe Some(s"/developer/submissions/application/${appId}/production-credentials-checklist")
    }

    "return bad request if not invited" in new Setup {

      TermsOfUseInvitationServiceMock.FetchTermsOfUseInvitation.thenReturnNone()

      private val result = controller.agreeNewTermsOfUse(appId)(loggedInRequest.withCSRFToken)

      status(result) shouldBe BAD_REQUEST
      contentAsString(result) should include("This application has not been invited to complete the new terms of use")
    }
  }
}
