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
package dev.keliver.compose.remote

/**
 * What holds back a command sent from a screen the user does not see (design §45.8): the command is not put on the wire
 * until [isOpen], and never once [isDead] (the screen's visit was cancelled). Both may read snapshot state: the widget that
 * carries the wire reads them, so it recomposes when the screen is shown.
 */
@dev.keliver.compose.wire.KeliverGeneratedApi
public interface CommandGate {
  public val isOpen: Boolean
  public val isDead: Boolean
}
