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

package uk.gov.hmrc.apiplatform.modules.uplift.domain.models

import play.api.libs.json.{Format, Json, *}

import uk.gov.hmrc.apiplatform.modules.common.domain.models.{ApiContext, ApiIdentifier, ApiVersionNbr}

opaque type Subscribed = Boolean
object Subscribed {
  def apply(value: Boolean): Subscribed = value 
  extension (s: Subscribed)
    def toBoolean: Boolean = s
    def value: Subscribed = s

  given Format[Subscribed] = Format(Reads.BooleanReads, Writes.BooleanWrites)
}

case class ApiSubscriptions(subscriptions: Map[ApiIdentifier, Subscribed] = Map.empty[ApiIdentifier, Subscribed]) {
  def isSelected(id: ApiIdentifier): Boolean = subscriptions.get(id).map(_.toBoolean).getOrElse(false)
}

object ApiSubscriptions {

  implicit val keyReadsApiIdentifier: KeyReads[ApiIdentifier] = key =>
    key.split("###").toList match {
      case c :: v :: _ => JsSuccess(ApiIdentifier(ApiContext(c), ApiVersionNbr(v.replace("_", "."))))
      case _           => JsError(s"Cannot raise $key to an ApiIdentifier")
    }

  implicit val keyWritesApiIdentifier: KeyWrites[ApiIdentifier] = { id => s"${id.context.value}###${id.versionNbr.value.replace(".", "_")}" }

  given Format[ApiSubscriptions] = Json.format[ApiSubscriptions]
}
