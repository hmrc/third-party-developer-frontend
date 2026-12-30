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

import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

import play.api.libs.json.*
import play.api.libs.ws.WSBodyWritables.*
import uk.gov.hmrc.http.*
import uk.gov.hmrc.http.HttpReads.Implicits.*
import uk.gov.hmrc.http.client.HttpClientV2

import uk.gov.hmrc.apiplatform.modules.apis.domain.models.ServiceName
import uk.gov.hmrc.apiplatform.modules.common.domain.models.{ApiVersionNbr, ApplicationId, LaxEmailAddress, UserId}
import uk.gov.hmrc.apiplatform.modules.common.services.ApplicationLogger

@Singleton
class ServiceNowConnector @Inject (
    config: ServiceNowConnector.Config,
    http: HttpClientV2,
    metrics: ConnectorMetrics
  )(using ExecutionContext
  ) extends CommonResponseHandlers with ApplicationLogger {
  import ServiceNowConnector.*
  val api = API("service-now")

  private def getAuthToken()(using hc: HeaderCarrier): Future[Option[AuthResponse]] = metrics.record(api) {
    http.post(url"${config.serviceBaseUrl}/oauth_token.do")
      .withProxy
      .setHeader("content-type" -> "application/x-www-form-urlencoded")
      .withBody(Map(
        "grant_type"    -> "password",
        "client_id"     -> config.clientId,
        "client_secret" -> config.clientSecret,
        "username"      -> config.username,
        "password"      -> config.password
      )).execute[Option[AuthResponse]] recover { case NonFatal(e) => None }
  }

  def createCredRequest(credRequest: CredRequest)(using hc: HeaderCarrier): Future[Option[Int]] = metrics.record(api) {
    getAuthToken().flatMap {
      case Some(token) =>
        http.post(url"${config.serviceBaseUrl}/api/x_ukrc_esi/external_software_integration/CreateCase")
          .withProxy
          .setHeader("authorization" -> s"bearer ${token.accessToken}")
          .withBody(Json.toJson(credRequest))
          .execute[HttpResponse]
          .map(response => Some(response.status))
      case None        => Future.successful(None)
    }
  }
}

object ServiceNowConnector {
  case class Config(serviceBaseUrl: String, clientId: String, clientSecret: String, username: String, password: String)
  case class AuthResponse(accessToken: String)
  given Reads[AuthResponse] = (__ \ "access_token").read[String].map(AuthResponse(_))

  case class SNSubscriptions(serviceName: ServiceName, apiVersion: ApiVersionNbr)

  case class CredRequest(
      applicationId: ApplicationId,
      applicationName: String,
      subordinateAppId: Option[ApplicationId],
      subscriptions: List[SNSubscriptions],
      requesterEmail: LaxEmailAddress,
      requesterFirstName: String,
      requesterSurname: String,
      requesterUserId: UserId
    )
  given Format[SNSubscriptions] = Json.format[SNSubscriptions]
  given Format[CredRequest]     = Json.format[CredRequest]

}
