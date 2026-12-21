/*
 * Copyright 2025 HM Revenue & Customs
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

package uk.gov.hmrc.thirdpartydeveloperfrontend.controllers.endpointauth

/** This spec checks that certain routes have different responses to Administrator users compared to Developer users. It is specifically when a Production app is in Production
  * status, i.e. after it is approved through Gatekeeper. It is used mainly to test for error conditions
  */
class NewJourneyAdminUserProdStatusProductionEndpointScenarioSpec extends EndpointScenarioSpec
    with IsNewJourneyStandardApplication
    with UserIsAdmin
    with UserIsAuthenticated
    with AppDeployedToProductionEnvironment
    with AppHasProductionStatus {

  override def getExpectedResponse(endpoint: Endpoint): Response = {
    endpoint match {
      case Endpoint("GET", "/developer/registration", _)                                    => Redirect("/developer/applications")
      case Endpoint("POST", "/developer/registration", _)                                   => BadRequest()
      case Endpoint("GET", "/developer/reset-password/error", _)                            => BadRequest()
      case Endpoint("GET", "/developer/applications/:id/add/success", _)                    => NotFound()
      case Endpoint(_, "/developer/applications/:id/details/change-tc-and-priv-pol-url", _) => Forbidden()
      case Endpoint(_, "/developer/applications/:id/change-app-name-and-desc", _)           => Forbidden()
      case Endpoint("POST", "/developer/applications/:id/change-subscription", _)           => BadRequest()
      case Endpoint("GET", "/developer/applications/:id/details/terms-of-use", _)           => BadRequest()

      case Endpoint("POST", "/developer/applications/:id/delete-subordinate", _)                      =>
        Error("uk.gov.hmrc.http.ForbiddenException: Only standard subordinate applications can be deleted by admins")
      case Endpoint("GET", "/developer/applications/:id/agree-new-terms-of-use", _)                   =>
        Redirect(s"/developer/submissions/application/${applicationId}/view-answers")
      case Endpoint("GET", "/developer/applications/:id/we-will-check-your-answers", _)               =>
        Redirect(s"/developer/applications/${applicationId}/sell-resell-or-distribute-your-software")
      case Endpoint("POST", "/developer/applications/:id/sell-resell-or-distribute-your-software", _) =>
        Redirect(s"/developer/submissions/application/${applicationId}/production-credentials-checklist")
      case Endpoint(_, "/developer/submissions/application/:aid/production-credentials-checklist", _) => Success()    // can be in 'production' state for new terms of use
      case Endpoint(_, "/developer/submissions/application/:aid/cancel-request", _)                   => BadRequest() // must not be in production state
      case Endpoint("GET", "/developer/submissions/application/:aid/check-answers", _)                =>
        Redirect(s"/developer/submissions/application/${applicationId}/production-credentials-checklist")
      case Endpoint("GET", "/developer/submissions/application/:aid/submit-request", _)               =>
        Redirect(s"/developer/submissions/application/${applicationId}/production-credentials-checklist")
      case Endpoint(_, "/developer/submissions/application/:aid/start-using-your-application", _)     => NotFound()   // must be in pre-production state
      case Endpoint(_, path, _) if path.startsWith("/developer/applications/:id/request-check")       => BadRequest()
      case Endpoint(_, path, _) if path.startsWith("/developer/applications/:id/check-your-answers")  => BadRequest()

      case _ => getEndpointSuccessResponse(endpoint)
    }
  }

}
