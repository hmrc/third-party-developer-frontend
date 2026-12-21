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

package uk.gov.hmrc.thirdpartydeveloperfrontend.config

import scala.jdk.CollectionConverters.*

import com.google.inject.{Inject, Provider, Singleton}

import play.api.{ConfigLoader, Configuration}
import uk.gov.hmrc.play.bootstrap.config.ServicesConfig

import uk.gov.hmrc.apiplatform.modules.apis.domain.models.ServiceName
import uk.gov.hmrc.apiplatform.modules.submissions.services.RequestProductionCredentials
import uk.gov.hmrc.thirdpartydeveloperfrontend.connectors.{ApiPlatformDeskproConnector, ServiceNowConnector}

@Singleton
class RequestProductionCredentialsConfigProvider @Inject() (config: Configuration) extends Provider[RequestProductionCredentials.Config] {

  override def get(): RequestProductionCredentials.Config = {
    val serviceNames = config.underlying.getStringList("service-now.serviceNames").asScala.map(ServiceName(_)).toSet
    RequestProductionCredentials.Config(serviceNames)
  }
}
