package com.oneclick.locationfinder.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.update.ChangelogEntry
import com.oneclick.locationfinder.core.update.UpdateChangelog

/**
 * Structured "What's new" card shared by both update surfaces (the
 * mandatory gate and the optional bottom sheet): renders the manifest's
 * free-form releaseNotes through the pure [UpdateChangelog] parser —
 * `-`/`*`/`•` lines become emerald bullet items, everything else stays a
 * paragraph. Bangla-safe line heights come from the theme type scale.
 * Renders nothing when there are no notes.
 */
@Composable
fun UpdateChangelogCard(
    title: String,
    notes: String,
    modifier: Modifier = Modifier,
) {
    val entries = remember(notes) { UpdateChangelog.parse(notes) }
    if (entries.isEmpty()) return

    AppCard(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        entries.forEach { entry ->
            when (entry) {
                is ChangelogEntry.Bullet -> BulletRow(entry.text)
                is ChangelogEntry.Paragraph -> Text(
                    text = entry.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.BulletRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}
