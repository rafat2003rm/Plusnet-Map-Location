package com.oneclick.locationfinder.feature.customers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.ui.strings.AppStrings
import java.util.Locale

/**
 * One saved customer row/card. Drafts (coordinates captured, name pending)
 * are visually distinct and carry the "Add Customer Name" action; named
 * records show quick actions.
 *
 * Layout is narrow-screen safe (v3.2.1 audit fix): the header row only
 * holds avatar + text (weight 1f), and Navigate/Edit/Delete live in a
 * full-width action row underneath, so long names, long coordinate
 * strings and large font scales wrap/ellipsize inside the card instead
 * of being clipped at the screen edge.
 */
@Composable
fun CustomerCard(
    customer: CustomerLocationEntity,
    strings: AppStrings,
    locale: Locale,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onNavigate: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onAddName: (() -> Unit)? = null,
) {
    val isDraft = customer.isDraft || customer.name.isBlank()
    val containerColor = if (isDraft) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isDraft) {
                    Modifier.border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.tertiary,
                        shape = MaterialTheme.shapes.medium,
                    )
                } else {
                    Modifier
                }
            )
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isDraft) {
                        Icon(
                            Icons.Filled.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        Text(
                            text = customer.name.trim().firstOrNull()?.toString() ?: "•",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (isDraft) strings.unnamedLocation else customer.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = Format.coordinatePair(customer.latitude, customer.longitude),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        softWrap = true,
                    )
                    val accuracy = Format.accuracy(customer.accuracyMeters)
                    val meta = buildList {
                        add(Format.dateTime(customer.createdAt, locale))
                        if (accuracy.isNotEmpty()) add("${strings.accuracyLabel} $accuracy")
                        if (customer.category.isNotBlank()) add(customer.category)
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (customer.notes.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = customer.notes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onNavigate) {
                    Icon(
                        Icons.Filled.Send,
                        contentDescription = strings.navigate,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (isDraft && onAddName != null) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAddName,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.addCustomerName)
                }
            } else if (onEdit != null || onDelete != null) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onNavigate, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Send, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(strings.navigate, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (onEdit != null) {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Filled.Edit, contentDescription = strings.edit)
                        }
                    }
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = strings.delete,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}
