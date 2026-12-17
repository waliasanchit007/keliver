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
package example.bridge

// Stand-ins for what keliver-bridge-codegen writes into a contract module: each <Name>Bridge's constants and
// its MANIFEST_ITEM (MS4-26). ShopActions comes first here so the plugin's sorting by name is visible.
public object ShopActionsBridge {
  public const val NAME: String = "ShopActions"
  public const val VERSION: Int = 2
  public const val SHAPE: String = "41f790d0806bed0b"
  public const val MANIFEST_ITEM: String = "keliver.bridges[ShopActions@2#41f790d0806bed0b]"
}

public object PingBridge {
  public const val NAME: String = "Ping"
  public const val VERSION: Int = 1
  public const val SHAPE: String = "57e682e4174104ca"
  public const val MANIFEST_ITEM: String = "keliver.bridges[Ping@1#57e682e4174104ca]"
}
