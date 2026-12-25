/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver

/**
 * The one argument of an event whose newer value makes an older, undelivered one of the same widget and event useless: a
 * state report (a scroll position). The host keeps only the newest undelivered one, so a slow guest gets no backlog of
 * them and no other event waits behind it.
 */
public interface SupersedableEventArg {
  /** Only an older argument of the same kind is replaced (null is a kind): two kinds of one event each keep their newest. */
  public val supersedeKind: Any? get() = null

  /** This argument merged with [older], the undelivered one it replaces; null if both must be delivered. */
  public fun superseding(older: Any): Any?
}
