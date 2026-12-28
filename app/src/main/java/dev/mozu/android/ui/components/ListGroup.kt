package dev.mozu.android.ui.components

import android.annotation.SuppressLint
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.mozu.android.R
import dev.mozu.android.ui.theme.Spacing

private val BadgeSize = 40.dp

/** ListGroup に並べる行。角の丸みは位置に応じて ListGroup が決める。 */
class ListGroupScope {
    internal val rows = mutableListOf<@Composable (ListItemShapes) -> Unit>()

    fun row(content: @Composable (shapes: ListItemShapes) -> Unit) {
        rows += content
    }
}

/** 関連する項目をひとまとまりに見せる、Material 3 のセグメント型リスト。 */
@Composable
fun ListGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: ListGroupScope.() -> Unit,
) {
    val rows = ListGroupScope().apply(content).rows
    Column(modifier.fillMaxWidth()) {
        title?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = Spacing.md, bottom = Spacing.sm).semantics {
                    heading()
                },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            rows.forEachIndexed { index, row ->
                row(ListItemDefaults.segmentedShapes(index, rows.size))
            }
        }
        footer?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = Spacing.md, end = Spacing.md, top = Spacing.sm),
            )
        }
    }
}

/** ダークテーマでも項目が背景より明るく見えるようにする。 */
@Composable
fun listGroupColors(): ListItemColors = ListItemDefaults.segmentedColors(
    containerColor = MaterialTheme.colorScheme.surfaceBright,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceBright,
)

/** 別の画面や操作につながる行。 */
fun ListGroupScope.actionRow(
    title: String,
    supporting: String? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = { MozuIcon(R.drawable.ic_chevron_right) },
    needsAttention: Boolean = false,
    onClick: () -> Unit,
) = row { shapes ->
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        colors = listGroupColors(),
        leadingContent = leading,
        trailingContent = trailing,
        supportingContent = supporting?.let {
            {
                Text(
                    it,
                    color = if (needsAttention) {
                        MaterialTheme.colorScheme.error
                    } else {
                        Color.Unspecified
                    },
                )
            }
        },
    ) { Text(title) }
}

fun ListGroupScope.switchRow(
    title: String,
    supporting: String? = null,
    leading: @Composable (() -> Unit)? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) = row { shapes ->
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = shapes,
        colors = listGroupColors(),
        leadingContent = leading,
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        supportingContent = supporting?.let { { Text(it) } },
    ) { Text(title) }
}

fun ListGroupScope.radioRow(
    title: String,
    supporting: String? = null,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = row { shapes ->
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        shapes = shapes,
        colors = listGroupColors(),
        enabled = enabled,
        leadingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        supportingContent = supporting?.let { { Text(it) } },
    ) { Text(title) }
}

fun ListGroupScope.sliderRow(
    title: String,
    supporting: String? = null,
    value: Float,
    valueLabel: String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
) = row { shapes ->
    SegmentedListItem(shapes = shapes, colors = listGroupColors()) {
        Column {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, modifier = Modifier.weight(1f))
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            supporting?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val state = remember(steps, range) { SliderState(value, steps, range) }
            state.value = value
            Slider(
                state = state,
                onValueChange = onValueChange,
                modifier = Modifier.semantics {
                    contentDescription = title
                    stateDescription = valueLabel
                },
            )
        }
    }
}

/** 入力欄やボタンなど、自由な内容の行。 */
fun ListGroupScope.contentRow(content: @Composable () -> Unit) = row { shapes ->
    SegmentedListItem(shapes = shapes, colors = listGroupColors()) { content() }
}

@Composable
fun MozuIcon(
    @DrawableRes id: Int,
    contentDescription: String? = null,
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
) {
    Icon(painterResource(id), contentDescription, modifier)
}

/** 一覧の先頭に置く、丸い背景つきのアイコン。 */
@Composable
fun BadgeIcon(
    @DrawableRes id: Int,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(shape = CircleShape, color = containerColor, contentColor = contentColor) {
        Box(modifier = Modifier.size(BadgeSize), contentAlignment = Alignment.Center) {
            MozuIcon(id)
        }
    }
}
