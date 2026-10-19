package com.touchbase.user.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Shared list / layout building blocks for the customer app (mirrors the agent app).
 *
 * Layout rules baked in here (so individual screens don't re-introduce the
 * squeezed-column bugs seen on the ledger):
 *  - flexible text always sits in a Modifier.weight(1f) slot and ellipsizes;
 *  - fixed text (amounts, dates, counts) is maxLines = 1 / softWrap = false so it
 *    can never be squeezed into a one-character-wide column;
 *  - spacing follows the 4 / 8 / 12 / 16 / 24 dp scale.
 */

/** Standard corner radius for list cards across the app. */
val ListCardShape = RoundedCornerShape(16.dp)

/** Standard corner radius for hero / summary cards. */
val HeroCardShape = RoundedCornerShape(24.dp)

/**
 * Human label for a payment method code such as "MOBILE_MONEY" -> "Mobile money".
 */
fun paymentMethodLabel(method: String): String {
    val m = method.trim()
    if (m.isEmpty()) return "Payment"
    return when (m.uppercase(Locale.ROOT)) {
        "MOBILE_MONEY", "MOMO", "MOBILEMONEY" -> "Mobile money"
        "CASH" -> "Cash"
        "BANK", "BANK_TRANSFER" -> "Bank transfer"
        "CARD" -> "Card"
        "PAYSTACK" -> "Paystack"
        else -> m.replace("_", " ").lowercase(Locale.ROOT).replaceFirstChar { it.uppercaseChar() }
    }
}

/** Leading icon for a payment method code. */
fun paymentMethodIcon(method: String): ImageVector {
    val m = method.uppercase(Locale.ROOT)
    return when {
        m.contains("MOBILE") || m.contains("MOMO") -> Icons.Filled.PhoneAndroid
        m.contains("CASH") -> Icons.Filled.Payments
        m.contains("BANK") -> Icons.Filled.AccountBalance
        m.contains("CARD") -> Icons.Filled.CreditCard
        else -> Icons.Filled.Receipt
    }
}

/**
 * Cleans up a raw payment reference for display: strips gateway prefixes such as
 * "paystack:" and returns "" when there is nothing meaningful to show.
 */
fun formatPaymentReference(reference: String): String {
    val raw = reference.trim()
    if (raw.isEmpty()) return ""
    val idx = raw.indexOf(':')
    val stripped = if (idx in 1..15 && raw.substring(0, idx).all { it.isLetter() }) {
        raw.substring(idx + 1).trim()
    } else {
        raw
    }
    return stripped
}

/** Shortens a long string by keeping its start and end ("SPU_MUT…01N7HE"). */
fun middleEllipsize(text: String, maxChars: Int = 22): String {
    if (text.length <= maxChars || maxChars < 5) return text
    val keep = maxChars - 1
    val head = (keep + 1) / 2
    val tail = keep - head
    return text.take(head) + "…" + text.takeLast(tail)
}

/** "04 Oct 2026 · 14:32" — empty-safe. */
fun formatDateTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return "—"
    return try {
        SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()).format(Date(epochMillis))
    } catch (_: Exception) {
        "—"
    }
}

/**
 * Compact, single-card ledger/payment list item:
 *
 *  [icon]  Mobile money                     GH₵ 150
 *          04 Oct 2026 · 14:32
 *          Ref SPU_MUTHEYZ6_3401N7HE
 *
 * `title` defaults to the method label; callers listing many customers can pass
 * the customer name as title and the method goes into the subtitle instead.
 */
@Composable
fun PaymentListItem(
    method: String,
    amountText: String,
    epochMillis: Long,
    reference: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    amountColor: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    onClick: (() -> Unit)? = null
) {
    val methodLabel = paymentMethodLabel(method)
    val ref = formatPaymentReference(reference)
    val headline = title?.takeIf { it.isNotBlank() } ?: methodLabel
    val dateLine = if (title != null && title.isNotBlank()) {
        "$methodLabel · ${formatDateTime(epochMillis)}"
    } else {
        formatDateTime(epochMillis)
    }
    Card(
        shape = ListCardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBadge(icon = paymentMethodIcon(method))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = amountText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = amountColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = dateLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (ref.isNotEmpty()) {
                    Text(
                        text = "Ref ${middleEllipsize(ref, 28)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Tinted circular icon used as the leading element of list items. */
@Composable
fun IconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    size: Int = 40
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .background(tint.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((size * 0.55f).dp))
    }
}

/**
 * Section header: title on the left (ellipsized), optional trailing label
 * (e.g. "12 entries") that is never squeezed.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!trailing.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Label / value pair on a single line. The label keeps its natural width, the
 * value takes the remaining space and ellipsizes (end-aligned).
 */
@Composable
fun LabelValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    valueWeight: FontWeight = FontWeight.SemiBold
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = valueWeight,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Friendly empty state used inside lists and cards. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null
) {
    Card(
        shape = ListCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconBadge(icon = icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 48)
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** Centered loading indicator with an optional caption. */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    message: String? = null
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        if (!message.isNullOrBlank()) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
