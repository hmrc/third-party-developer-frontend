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

package uk.gov.hmrc.apiplatform.modules.submissions.services

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future.successful

import org.mockito.captor.ArgCaptor

import uk.gov.hmrc.http.HeaderCarrier

import uk.gov.hmrc.apiplatform.modules.apis.domain.models.{ApiAccessType, ApiStatus, ApiVersion, ServiceName}
import uk.gov.hmrc.apiplatform.modules.applications.core.domain.models.{ApplicationName, ApplicationWithCollaboratorsFixtures}
import uk.gov.hmrc.apiplatform.modules.commands.applications.domain.models.CommandFailures
import uk.gov.hmrc.apiplatform.modules.common.domain.models.*
import uk.gov.hmrc.apiplatform.modules.common.domain.models.LaxEmailAddress.StringSyntax.toLaxEmail
import uk.gov.hmrc.apiplatform.modules.submissions.SubmissionsTestData
import uk.gov.hmrc.apiplatform.modules.submissions.connectors.ThirdPartyApplicationSubmissionsConnector
import uk.gov.hmrc.apiplatform.modules.submissions.domain.models.ErrorDetails
import uk.gov.hmrc.apiplatform.modules.tpd.core.domain.models.User
import uk.gov.hmrc.apiplatform.modules.tpd.session.domain.models.UserSession
import uk.gov.hmrc.apiplatform.modules.tpd.test.data.UserTestData
import uk.gov.hmrc.apiplatform.modules.tpd.test.utils.LocalUserIdTracker
import uk.gov.hmrc.thirdpartydeveloperfrontend.builder.SubscriptionsBuilder
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.ServiceNowConnector.CredRequest
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.{ApiPlatformDeskproConnector, ApmConnectorApplicationModule, ServiceNowConnector}
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.apidefinitions.APISubscriptionStatus
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.CreateTicketRequest
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.subscriptions.ApiSubscriptionFields
import uk.gov.hmrc.thirdpartydeveloperfrontend.mocks.connectors.{ApmConnectorCommandModuleMockModule, ApmConnectorMockModule}
import uk.gov.hmrc.thirdpartydeveloperfrontend.utils.{AsyncHmrcSpec, CollaboratorTracker}

class RequestProductionCredentialsSpec extends AsyncHmrcSpec
    with CollaboratorTracker
    with LocalUserIdTracker
    with SubmissionsTestData
    with ApplicationWithCollaboratorsFixtures
    with SubscriptionsBuilder
    with UserTestData {

  trait Setup extends ApmConnectorMockModule with ApmConnectorCommandModuleMockModule {
    given hc: HeaderCarrier                                                 = HeaderCarrier()
    val mockSubmissionsConnector: ThirdPartyApplicationSubmissionsConnector = mock[ThirdPartyApplicationSubmissionsConnector]

    val userId: UserId    = UserId.random
    val email             = "test@example.com".toLaxEmail
    val firstName: String = "bob"
    val lastName: String  = "example"
    val name: String      = s"$firstName $lastName"
    val developer: User   = standardDeveloper

    val userSession: UserSession = mock[UserSession]

    val devInSession: User = mock[User]

    when(userSession.developer).thenReturn(devInSession)
    when(devInSession.email).thenReturn(email)
    when(devInSession.displayedName).thenReturn(name)

    val mockApiPlatformDeskproConnector   = mock[ApiPlatformDeskproConnector]
    val mockServiceNowConnector           = mock[ServiceNowConnector]
    val mockApmConnectorApplicationModule = mock[ApmConnectorApplicationModule]

    val underTest =
      new RequestProductionCredentials(
        mockSubmissionsConnector,
        ApmConnectorCommandModuleMock.aMock,
        mockApmConnectorApplicationModule,
        mockApiPlatformDeskproConnector,
        mockServiceNowConnector,
        RequestProductionCredentials.Config(Set(ServiceName("business-details-api"))),
        clock
      )

    val app            = standardApp.withCollaborators(email.asAdministratorCollaborator).withAccess(standardAccess.copy(sellResellOrDistribute = Some(resellNo)))
    val applicationId  = app.id
    val clientId       = app.clientId
    val subordinateApp = app.inSandbox().withId(ApplicationId.random)

    val apiIdentifier1: ApiIdentifier                                = ApiIdentifier(ApiContext("api-context-one"), ApiVersionNbr("1.0"))
    val apiIdentifier2: ApiIdentifier                                = ApiIdentifier(ApiContext("api-context-two"), ApiVersionNbr("1.0"))
    val emptyFields: ApiSubscriptionFields.SubscriptionFieldsWrapper = emptySubscriptionFieldsWrapper(applicationId, clientId, apiIdentifier1.context, apiIdentifier1.versionNbr)

    val testAPISubscriptionStatus1: APISubscriptionStatus = APISubscriptionStatus(
      "Api one",
      ServiceName("api-one"),
      apiIdentifier1.context,
      ApiVersion(apiIdentifier1.versionNbr, ApiStatus.Beta, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val testAPISubscriptionStatus2: APISubscriptionStatus = APISubscriptionStatus(
      "Api two",
      ServiceName("api-two"),
      apiIdentifier2.context,
      ApiVersion(apiIdentifier2.versionNbr, ApiStatus.Stable, ApiAccessType.Public, List.empty, endpointsEnabled = true, awsRequestId = None),
      subscribed = true,
      requiresTrust = false,
      fields = emptyFields
    )

    val subscriptions = List(testAPISubscriptionStatus1, testAPISubscriptionStatus2)
  }

  "requestProductionCredentials" should {
    "successfully create a ticket if requester is responsible individual" in new Setup {
      val appAfterCommand = app.withName(ApplicationName("New app name"))
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccess(appAfterCommand)
      when(mockSubmissionsConnector.fetchLatestSubmission(eqTo(applicationId))(using *)).thenReturn(successful(Some(submittedSubmission)))
      when(mockApmConnectorApplicationModule.fetchLinkedSubordinateApplication(applicationId)).thenReturn(successful(Some(subordinateApp)))
      when(mockApiPlatformDeskproConnector.createTicket(*, *)).thenReturn(successful(Some("ref")))
      val result          = await(underTest.requestProductionCredentials(app, userSession, true, false, subscriptions))

      result.isRight shouldBe true
      result shouldBe Right(appAfterCommand)

      val ticketCapture = ArgCaptor[CreateTicketRequest]
      verify(mockApiPlatformDeskproConnector).createTicket(ticketCapture.capture, *)
      ticketCapture.value.subject shouldBe "Production Application Credential Request"
      ticketCapture.value.email shouldBe email.text
      ticketCapture.value.message should include(s"$name has submitted their application ${appAfterCommand.name} for production use on the Developer Hub.")
      ticketCapture.value.message should include("ToU - Submitted")
      ticketCapture.value.message should include("In House developer")
      ticketCapture.value.message should include("Subscriptions:")
      ticketCapture.value.message should include("Api one 1.0 (Beta)")
      ticketCapture.value.message should include("Api two 1.0 (Stable)")
      ticketCapture.value.applicationId shouldBe Some(app.id.toString)
      ticketCapture.value.sandboxApplicationId shouldBe Some(subordinateApp.id.toString)
      ticketCapture.value.supportReason shouldBe Some("Production Application Credential Request")
      ticketCapture.value.reasonKey shouldBe Some("prod-app-credentials")
    }

    "successfully create only a service now ticket if MTD ITSA subscription" in new Setup {
      val appAfterCommand = app.withName(ApplicationName("New app name"))
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccess(appAfterCommand)
      when(mockSubmissionsConnector.fetchLatestSubmission(eqTo(applicationId))(using *)).thenReturn(successful(Some(submittedSubmission)))
      when(mockApmConnectorApplicationModule.fetchLinkedSubordinateApplication(applicationId)).thenReturn(successful(Some(subordinateApp)))
      when(mockApiPlatformDeskproConnector.createTicket(*, *)).thenReturn(successful(Some("ref")))
      when(mockServiceNowConnector.createCredRequest(*)(using *)).thenReturn(successful(Some(200)))
      val result          =
        await(underTest.requestProductionCredentials(app, userSession, true, false, List(testAPISubscriptionStatus1.copy(serviceName = ServiceName("business-details-api")))))

      result.isRight shouldBe true
      result shouldBe Right(appAfterCommand)

      val requestCapture = ArgCaptor[CredRequest]
      verify(mockServiceNowConnector).createCredRequest(requestCapture.capture)(using *)
      requestCapture.value.applicationId shouldBe app.id
      verify(mockApiPlatformDeskproConnector, never).createTicket(*, *)
    }

    "successfully create a ticket if terms of use uplift and requester is responsible individual" in new Setup {
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccess(app)
      when(mockSubmissionsConnector.fetchLatestSubmission(eqTo(applicationId))(using *)).thenReturn(successful(Some(aSubmission)))
      when(mockApiPlatformDeskproConnector.createTicket(*, *)).thenReturn(successful(Some("ref")))
      val result = await(underTest.requestProductionCredentials(app, userSession, true, true, List.empty))

      result.isRight shouldBe true
      result shouldBe Right(app)

      val ticketCapture = ArgCaptor[CreateTicketRequest]
      verify(mockApiPlatformDeskproConnector).createTicket(ticketCapture.capture, *)
      ticketCapture.value.subject shouldBe "Terms of Use - Uplift Request"
      ticketCapture.value.fullName shouldBe name
      ticketCapture.value.email shouldBe email.text
      ticketCapture.value.message should include(app.name.toString)
      ticketCapture.value.message should include("for Terms of Use review")
      ticketCapture.value.applicationId shouldBe Some(app.id.toString)
      ticketCapture.value.sandboxApplicationId shouldBe None
      ticketCapture.value.supportReason shouldBe Some("Terms of Use Uplift Request")
      ticketCapture.value.reasonKey shouldBe Some("terms-of-use-uplift")

      verify(mockApmConnectorApplicationModule, never).fetchLinkedSubordinateApplication(*[ApplicationId])(using *)
    }

    "successfully creates a ticket WITHOUT the sandboxId if the sandbox application is not found" in new Setup {
      val appAfterCommand = app.withName(ApplicationName("New app name"))
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccess(appAfterCommand)
      when(mockSubmissionsConnector.fetchLatestSubmission(eqTo(applicationId))(using *)).thenReturn(successful(Some(submittedSubmission)))
      when(mockApmConnectorApplicationModule.fetchLinkedSubordinateApplication(applicationId)).thenReturn(successful(None))
      when(mockApiPlatformDeskproConnector.createTicket(*, *)).thenReturn(successful(Some("ref")))
      val result          = await(underTest.requestProductionCredentials(app, userSession, true, false, subscriptions))

      result.isRight shouldBe true
      result shouldBe Right(appAfterCommand)

      val ticketCapture = ArgCaptor[CreateTicketRequest]
      verify(mockApiPlatformDeskproConnector).createTicket(ticketCapture.capture, *)
      ticketCapture.value.subject shouldBe "Production Application Credential Request"
      ticketCapture.value.email shouldBe email.text
      ticketCapture.value.message should include(s"$name has submitted their application ${appAfterCommand.name} for production use on the Developer Hub.")
      ticketCapture.value.message should include("ToU - Submitted")
      ticketCapture.value.message should include("In House developer")
      ticketCapture.value.message should include("Subscriptions:")
      ticketCapture.value.message should include("Api one 1.0 (Beta)")
      ticketCapture.value.message should include("Api two 1.0 (Stable)")
      ticketCapture.value.applicationId shouldBe Some(app.id.toString)
      ticketCapture.value.sandboxApplicationId shouldBe None
      ticketCapture.value.supportReason shouldBe Some("Production Application Credential Request")
      ticketCapture.value.reasonKey shouldBe Some("prod-app-credentials")
    }

    "not create a ticket if terms of use uplift and requester is responsible individual but submission is passed" in new Setup {
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccess(app)
      when(mockSubmissionsConnector.fetchLatestSubmission(eqTo(applicationId))(using *)).thenReturn(successful(Some(grantedSubmission)))
      val result = await(underTest.requestProductionCredentials(app, userSession, true, true, List.empty))

      result.isRight shouldBe true
      result shouldBe Right(app)

      verify(mockApmConnectorApplicationModule, never).fetchLinkedSubordinateApplication(*[ApplicationId])(using *)
      verify(mockApiPlatformDeskproConnector, never).createTicket(*, *)
    }

    "not create a ticket if requester is not responsible individual" in new Setup {
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccess(app)
      when(mockSubmissionsConnector.fetchLatestSubmission(eqTo(applicationId))(using *)).thenReturn(successful(Some(aSubmission)))
      val result = await(underTest.requestProductionCredentials(app, userSession, false, false, List.empty))

      result.isRight shouldBe true
      result shouldBe Right(app)

      verify(mockApmConnectorApplicationModule, never).fetchLinkedSubordinateApplication(*[ApplicationId])(using *)
      verify(mockApiPlatformDeskproConnector, never).createTicket(*, *)
    }

    "fails to create a ticket if the application is not in the correct state" in new Setup {
      ApmConnectorCommandModuleMock.Dispatch.thenFailsWith(CommandFailures.GenericFailure("App is not in TESTING state"))

      val result = await(underTest.requestProductionCredentials(app, userSession, true, false, List.empty))
      result.isLeft shouldBe true
      result.left.value shouldBe ErrorDetails("submitSubmission001", s"Submission failed - App is not in TESTING state")

      verify(mockApmConnectorApplicationModule, never).fetchLinkedSubordinateApplication(*[ApplicationId])(using *)
      verify(mockApiPlatformDeskproConnector, never).createTicket(*, *)
    }

    "fails to create a ticket if the submission is not found" in new Setup {
      ApmConnectorCommandModuleMock.Dispatch.thenReturnsSuccess(app)
      when(mockSubmissionsConnector.fetchLatestSubmission(eqTo(applicationId))(using *)).thenReturn(successful(None))

      val result = await(underTest.requestProductionCredentials(app, userSession, true, false, List.empty))

      result.isLeft shouldBe true
      result.left.value shouldBe ErrorDetails("submitSubmission001", s"No submission record found for ${applicationId}")

      verify(mockApmConnectorApplicationModule, never).fetchLinkedSubordinateApplication(*[ApplicationId])(using *)
      verify(mockApiPlatformDeskproConnector, never).createTicket(*, *)
    }

    "fails to create a ticket if application already exists" in new Setup {
      ApmConnectorCommandModuleMock.Dispatch.thenFailsWith(CommandFailures.DuplicateApplicationName("New app name"))

      val result = await(underTest.requestProductionCredentials(app, userSession, true, false, List.empty))
      result.isLeft shouldBe true
      result.left.value shouldBe ErrorDetails("submitSubmission001", s"Submission failed - An application already exists for the name 'New app name' ")

      verify(mockApmConnectorApplicationModule, never).fetchLinkedSubordinateApplication(*[ApplicationId])(using *)
      verify(mockApiPlatformDeskproConnector, never).createTicket(*, *)
    }

    "fails to create a ticket if application name is invalid" in new Setup {
      ApmConnectorCommandModuleMock.Dispatch.thenFailsWith(CommandFailures.InvalidApplicationName("Rude word name"))

      val result = await(underTest.requestProductionCredentials(app, userSession, true, false, List.empty))
      result.isLeft shouldBe true
      result.left.value shouldBe ErrorDetails("submitSubmission001", s"Submission failed - The application name 'Rude word name' contains words that are prohibited")

      verify(mockApmConnectorApplicationModule, never).fetchLinkedSubordinateApplication(*[ApplicationId])(using *)
      verify(mockApiPlatformDeskproConnector, never).createTicket(*, *)
    }
  }
}
