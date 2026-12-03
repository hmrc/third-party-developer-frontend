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

import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}

import play.api.libs.json.{Format, Json, OFormat}
import play.api.libs.ws.writeableOf_JsValue
import uk.gov.hmrc.http.HttpReads.Implicits.*
import uk.gov.hmrc.http.client.HttpClientV2
import uk.gov.hmrc.http.{HeaderCarrier, *}

import uk.gov.hmrc.apiplatform.modules.common.domain.models.LaxEmailAddress
import uk.gov.hmrc.apiplatform.modules.common.services.ApplicationLogger
import uk.gov.hmrc.thirdpartydeveloperfrontend.domain.models.connectors.{CreateTicketRequest, DeskproTicket}

@Singleton
class ApiPlatformDeskproConnector @Inject() (
    config: ApiPlatformDeskproConnector.Config,
    http: HttpClientV2,
    metrics: ConnectorMetrics
  )(using ExecutionContext
  ) extends CommonResponseHandlers with ApplicationLogger {

  import ApiPlatformDeskproConnector._

  val api = API("api-platform-deskpro")

  def createTicket(createRequest: CreateTicketRequest, hc: HeaderCarrier): Future[Option[String]] = metrics.record(api) {
    given headerCarrier: HeaderCarrier = hc.copy(authorization = Some(Authorization(config.authToken)))
    http.post(url"${config.serviceBaseUrl}/ticket")
      .withBody(Json.toJson(createRequest))
      .execute[CreateTicketResponse]
      .map(_.ref)
  }

  def getTicketsForUser(email: LaxEmailAddress, status: Option[String], hc: HeaderCarrier): Future[List[DeskproTicket]] = metrics.record(api) {
    given headerCarrier: HeaderCarrier = hc.copy(authorization = Some(Authorization(config.authToken)))
    http.post(url"${config.serviceBaseUrl}/ticket/query")
      .withBody(Json.toJson(GetTicketsByEmailRequest(email, status)))
      .execute[List[DeskproTicket]]
  }

  def updatePersonName(userEmailAddress: LaxEmailAddress, name: String, hc: HeaderCarrier): Future[UpdateProfileResult] = metrics.record(api) {
    given headerCarrier: HeaderCarrier = hc.copy(authorization = Some(Authorization(config.authToken)))
    http.put(url"${config.serviceBaseUrl}/person")
      .withBody(Json.toJson(UpdatePersonRequest(userEmailAddress, name)))
      .execute[ErrorOrUnit]
      .map(throwOr(UpdateProfileSuccess))
      .recover(handleUpstreamErrors[UpdateProfileResult](UpdateProfileFailed))
  }

  private def handleUpstreamErrors[A](returnIfError: A): PartialFunction[Throwable, A] = {
    case err: Throwable =>
      logger.warn("Exception occurred when calling Deskpro", err)
      err match {
        case _: HttpException | _: UpstreamErrorResponse => returnIfError
        case _                                           => throw err
      }
  }
}

object ApiPlatformDeskproConnector {
  case class Config(serviceBaseUrl: String, authToken: String)

  case class UpdatePersonRequest(email: LaxEmailAddress, name: String)

  object UpdatePersonRequest {
    given OFormat[UpdatePersonRequest] = Json.format[UpdatePersonRequest]
  }

  case class CreateTicketResponse(ref: Option[String])

  object CreateTicketResponse {
    given Format[CreateTicketResponse] = Json.format[CreateTicketResponse]
  }

  case class GetTicketsByEmailRequest(email: LaxEmailAddress, status: Option[String] = None)

  object GetTicketsByEmailRequest {
    given Format[GetTicketsByEmailRequest] = Json.format[GetTicketsByEmailRequest]
  }

  sealed trait UpdateProfileResult

  case object UpdateProfileSuccess extends UpdateProfileResult
  case object UpdateProfileFailed  extends UpdateProfileResult
}
