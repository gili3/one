package app.jarrabt.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val ChipShape = RoundedCornerShape(22.dp)

/**
 * The design's filter pill (brand/BRAND.md): white with a #C9DAD6 outline, filled Deep Teal with light text when selected,
 * at least 44dp tall. Material's own FilterChip paints the selected state pale mint with a grey outline, which is off-brand.
 */
@Composable
fun BrandChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val outline = if (isSystemInDarkTheme()) colors.outline else JarrabtColors.ChipBorder
    Surface(
        modifier = modifier.heightIn(min = 44.dp).clip(ChipShape).clickable(role = Role.Button, onClick = onClick),
        shape = ChipShape,
        color = if (selected) colors.primary else colors.surfaceContainerLowest,
        contentColor = if (selected) colors.onPrimary else colors.onSurface,
        border = BorderStroke(1.5.dp, if (selected) colors.primary else outline),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.onPrimary.takeIf { selected } ?: colors.primary)
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
