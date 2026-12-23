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
package dev.keliver.compose.core.composeui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.composeui.samples.native.generatedIconResolver
import dev.keliver.compose.core.widget.GenAssistChip1
import dev.keliver.compose.core.widget.GenButton1
import dev.keliver.compose.core.widget.GenCard1
import dev.keliver.compose.core.widget.GenColumn1
import dev.keliver.compose.core.widget.GenHorizontalDivider1
import dev.keliver.compose.core.widget.GenIcon1
import dev.keliver.compose.core.widget.GenLinearProgressIndicator1
import dev.keliver.compose.core.widget.GenLinearProgressIndicator2
import dev.keliver.compose.core.widget.GenListItem1
import dev.keliver.compose.core.widget.GenRow1
import dev.keliver.compose.core.widget.GenSurface1
import dev.keliver.compose.core.widget.GenText1
import dev.keliver.compose.core.widget.KeliverComposeCoreWidgetFactory
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.material3.ButtonColors
import dev.keliver.compose.material3.CardColors
import dev.keliver.compose.material3.ChipColors
import dev.keliver.compose.material3.ListItemColors
import dev.keliver.compose.material3overlays.composeui.ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.material3pickers.composeui.ComposeUiKeliverComposeMaterial3PickersWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetSystem
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.widget.Widget

/**
 * The generated root's widget system with only this group's renderers: the tests' own, so core's
 * tests never depend on keliver-compose-root-composeui, which depends on core (MS4-03).
 * keliverComposeWidgetSystem() there is the one a host uses. No sample here uses another group.
 */
internal fun coreWidgetSystem(fault: HostFault? = null): KeliverComposeWidgetSystem<@Composable (Modifier) -> Unit> {
  // The generated corpus's icons (MS4-05a): one name per allowlisted icon of icons-core.
  IconRegistry.install(listOf(testIcons, generatedIconResolver))
  return coreSystem(fault)
}

/**
 * A deliberate host bug (MS4-05a's canary, CorpusTest): the generated renderer of one widget is wrapped
 * so it drops one property, as a renderer that forgot to apply it would. The corpus must then report
 * the samples that set that property as different from native Compose; if it did not, its samples
 * could not see a host bug.
 */
internal enum class HostFault {
  TextIgnoresColor,
  SurfaceIgnoresContentColor,
  IconIgnoresTint,
  DividerIgnoresColor,
  RowIgnoresArrangement,
  ColumnIgnoresArrangement,
  ButtonIgnoresColors,
  AssistChipIgnoresColors,
  CardIgnoresColors,
  ListItemIgnoresColors,
  LinearProgressIgnoresTrackColor,

  /** MS4-05b's semantics canary (SemanticsCorpusTest): draws the same pixels, drops the accessibility label. */
  IconDropsContentDescription,
}

private class FaultyCoreFactory(
  private val inner: KeliverComposeCoreWidgetFactory<@Composable (Modifier) -> Unit>,
  private val fault: HostFault,
) : KeliverComposeCoreWidgetFactory<@Composable (Modifier) -> Unit> by inner {
  override fun GenText1(): GenText1<@Composable (Modifier) -> Unit> {
    val real = inner.GenText1()
    return if (fault == HostFault.TextIgnoresColor) {
      object : GenText1<@Composable (Modifier) -> Unit> by real {
        override fun color(color: Color) = Unit
      }
    } else {
      real
    }
  }

  override fun GenSurface1(): GenSurface1<@Composable (Modifier) -> Unit> {
    val real = inner.GenSurface1()
    return if (fault == HostFault.SurfaceIgnoresContentColor) {
      object : GenSurface1<@Composable (Modifier) -> Unit> by real {
        override fun contentColor(contentColor: Color?) = Unit
      }
    } else {
      real
    }
  }

  override fun GenIcon1(): GenIcon1<@Composable (Modifier) -> Unit> {
    val real = inner.GenIcon1()
    return when (fault) {
      HostFault.IconIgnoresTint -> object : GenIcon1<@Composable (Modifier) -> Unit> by real {
        override fun tint(tint: Color?) = Unit
      }
      HostFault.IconDropsContentDescription -> object : GenIcon1<@Composable (Modifier) -> Unit> by real {
        override fun contentDescription(contentDescription: String?) = real.contentDescription(null)
      }
      else -> real
    }
  }

  override fun GenHorizontalDivider1(): GenHorizontalDivider1<@Composable (Modifier) -> Unit> {
    val real = inner.GenHorizontalDivider1()
    return if (fault == HostFault.DividerIgnoresColor) {
      object : GenHorizontalDivider1<@Composable (Modifier) -> Unit> by real {
        override fun color(color: Color?) = Unit
      }
    } else {
      real
    }
  }

  override fun GenRow1(): GenRow1<@Composable (Modifier) -> Unit> {
    val real = inner.GenRow1()
    return if (fault == HostFault.RowIgnoresArrangement) {
      object : GenRow1<@Composable (Modifier) -> Unit> by real {
        override fun horizontalArrangement(horizontalArrangement: Arrangement.Horizontal) = Unit
      }
    } else {
      real
    }
  }

  override fun GenButton1(): GenButton1<@Composable (Modifier) -> Unit> {
    val real = inner.GenButton1()
    return if (fault == HostFault.ButtonIgnoresColors) {
      object : GenButton1<@Composable (Modifier) -> Unit> by real {
        override fun colors(colors: ButtonColors?) = Unit
      }
    } else {
      real
    }
  }

  override fun GenAssistChip1(): GenAssistChip1<@Composable (Modifier) -> Unit> {
    val real = inner.GenAssistChip1()
    return if (fault == HostFault.AssistChipIgnoresColors) {
      object : GenAssistChip1<@Composable (Modifier) -> Unit> by real {
        override fun colors(colors: ChipColors?) = Unit
      }
    } else {
      real
    }
  }

  override fun GenCard1(): GenCard1<@Composable (Modifier) -> Unit> {
    val real = inner.GenCard1()
    return if (fault == HostFault.CardIgnoresColors) {
      object : GenCard1<@Composable (Modifier) -> Unit> by real {
        override fun colors(colors: CardColors?) = Unit
      }
    } else {
      real
    }
  }

  override fun GenListItem1(): GenListItem1<@Composable (Modifier) -> Unit> {
    val real = inner.GenListItem1()
    return if (fault == HostFault.ListItemIgnoresColors) {
      object : GenListItem1<@Composable (Modifier) -> Unit> by real {
        override fun colors(colors: ListItemColors?) = Unit
      }
    } else {
      real
    }
  }

  override fun GenLinearProgressIndicator1(): GenLinearProgressIndicator1<@Composable (Modifier) -> Unit> {
    val real = inner.GenLinearProgressIndicator1()
    return if (fault == HostFault.LinearProgressIgnoresTrackColor) {
      object : GenLinearProgressIndicator1<@Composable (Modifier) -> Unit> by real {
        override fun trackColor(trackColor: Color?) = Unit
      }
    } else {
      real
    }
  }

  // MS4-51b: the per-frame overload (`progress = { … }`) has a track colour too.
  override fun GenLinearProgressIndicator2(): GenLinearProgressIndicator2<@Composable (Modifier) -> Unit> {
    val real = inner.GenLinearProgressIndicator2()
    return if (fault == HostFault.LinearProgressIgnoresTrackColor) {
      object : GenLinearProgressIndicator2<@Composable (Modifier) -> Unit> by real {
        override fun trackColor(trackColor: Color?) = Unit
      }
    } else {
      real
    }
  }

  override fun GenColumn1(): GenColumn1<@Composable (Modifier) -> Unit> {
    val real = inner.GenColumn1()
    return if (fault == HostFault.ColumnIgnoresArrangement) {
      object : GenColumn1<@Composable (Modifier) -> Unit> by real {
        override fun verticalArrangement(verticalArrangement: Arrangement.Vertical) = Unit
      }
    } else {
      real
    }
  }
}

/**
 * The icons the samples use, by their names. The product's icon groups (keliver-compose-icons-*-composeui)
 * depend on this module, so its tests resolve the few icons they draw themselves (each group's own
 * tests cover its resolver).
 */
private val testIcons = IconResolver { name ->
  when (name) {
    "Filled.Search" -> Icons.Filled.Search
    "Filled.Info" -> Icons.Filled.Info
    "Filled.Receipt" -> Icons.Filled.Receipt
    // icons-extended's two (PasswordTextField's eye): a host that ships that group draws them, the test host has no group.
    "Filled.Visibility" -> Icons.Filled.Visibility
    "Filled.VisibilityOff" -> Icons.Filled.VisibilityOff
    "Filled.ChevronRight" -> Icons.Filled.ChevronRight
    "AutoMirrored.Filled.ArrowBack" -> Icons.AutoMirrored.Filled.ArrowBack
    else -> null
  }
}

private fun coreSystem(fault: HostFault?): KeliverComposeWidgetSystem<@Composable (Modifier) -> Unit> = KeliverComposeWidgetSystem(
  KeliverCompose = TestRootWidgetFactory,
  KeliverComposeCore = ComposeUiKeliverComposeCoreWidgetFactory().let { if (fault == null) it else FaultyCoreFactory(it, fault) },
  KeliverComposeCoil = null,
  // The tests of the remote objects that moved out of core (TimeInput, the picker, sheet and tooltip states) run them.
  KeliverComposeMaterial3Pickers = ComposeUiKeliverComposeMaterial3PickersWidgetFactory(),
  KeliverComposeMaterial3Overlays = ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory(),
  absentWidget = {
    object : Widget<@Composable (Modifier) -> Unit> {
      override val value: @Composable (Modifier) -> Unit = {}
      override var modifier: KeliverModifier = KeliverModifier
    }
  },
)

/** The root has no widgets of its own: each group is a dependency. */
private object TestRootWidgetFactory : KeliverComposeWidgetFactory<@Composable (Modifier) -> Unit>
