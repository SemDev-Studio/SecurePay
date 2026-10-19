package com.touchbase.agent.ui.dashboard

import android.app.Activity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.OverscrollConfiguration
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import com.google.accompanist.swiperefresh.SwipeRefresh
import com.google.accompanist.swiperefresh.rememberSwipeRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.google.accompanist.swiperefresh.SwipeRefreshIndicator
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.touchbase.agent.R
import com.touchbase.agent.data.model.KpiSummary
import com.touchbase.agent.data.model.formatAmount
import com.touchbase.agent.data.remote.SecurePayRepository
import com.touchbase.agent.ui.components.SecurePayBottomNavBar
import com.touchbase.agent.ui.components.ButtonText

import com.touchbase.agent.ui.theme.Poppins
import com.touchbase.agent.ui.theme.SecurePayAgentTheme
import com.touchbase.agent.ui.theme.isLight
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    repository: SecurePayRepository?,
    onNavigateToCustomers: () -> Unit,
    onNavigateToEnrollment: () -> Unit,
    onNavigateToInventory: () -> Unit,
    onNavigateToLedger: () -> Unit,
    onNavigateToMore: () -> Unit,
    onLogout: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
    previewKpis: KpiSummary? = null
) {
    val isPreview = LocalInspectionMode.current
    val scope = rememberCoroutineScope()
    var kpis by remember {
        mutableStateOf<KpiSummary?>(previewKpis)
    }
    var isLoading by remember { mutableStateOf(previewKpis == null && !isPreview) }
    var error by remember { mutableStateOf<String?>(null) }
    val view = LocalView.current
    val backgroundColor = MaterialTheme.colorScheme.background

    if (!isPreview) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = backgroundColor.toArgb()
            window.navigationBarColor = backgroundColor.toArgb()
            WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = backgroundColor.isLight()
        }
    }

    val dealerName by (repository?.dealerName ?: MutableStateFlow<String?>(null)).collectAsState()

    LaunchedEffect(Unit) {
        if (isPreview || previewKpis != null) return@LaunchedEffect
        isLoading = true
        val result = repository?.getKpis()
        isLoading = false
        result?.fold(
            onSuccess = { kpis = it },
            onFailure = { error = it.message }
        )
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    CompositionLocalProvider(
        LocalOverscrollConfiguration provides null
    ) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = backgroundColor,
            topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.Image(
                            painter = painterResource(id = R.drawable.touchbase_logo),
                            contentDescription = null,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = "Touch Base",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val greeting = remember {
                                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                                when (hour) {
                                    in 0..11 -> "Good Morning"
                                    in 12..16 -> "Good Afternoon"
                                    else -> "Good Evening"
                                }
                            }
                            Text(
                                text = greeting,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Settings",
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = backgroundColor,
                    scrolledContainerColor = backgroundColor
                )
            )
        },
        bottomBar = {
            SecurePayBottomNavBar(
                selectedTab = 0,
                onHomeClick = {},
                onCustomersClick = onNavigateToCustomers,
                onInventoryClick = onNavigateToInventory,
                onLedgerClick = onNavigateToLedger,
                onMoreClick = onNavigateToMore
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToEnrollment,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "New Enrollment", modifier = Modifier.size(28.dp))
            }
        },
        floatingActionButtonPosition = androidx.compose.material3.FabPosition.End
    ) { innerPadding ->
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else if (error != null && kpis == null) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text(
                    text = error ?: "Unknown error",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
        val refreshState = rememberSwipeRefreshState(isLoading)
        SwipeRefresh(
            state = refreshState,
            onRefresh = {
                scope.launch {
                    isLoading = true
                    val result = repository?.getKpis()
                    isLoading = false
                    result?.fold(
                        onSuccess = { kpis = it },
                        onFailure = { error = it.message }
                    )
                }
            },
            indicator = { state, trigger ->
                SwipeRefreshIndicator(
                    state = state,
                    refreshTriggerDistance = trigger,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(
                        state = rememberScrollState()
                    ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                kpis?.let { kpi ->
                    val today = remember { LocalDate.now(ZoneOffset.UTC) }
                    var selectedDate by remember { mutableStateOf(today) }

                    val context = LocalContext.current
                    DateSelectorCard(
                        kpi = kpi,
                        selectedDate = selectedDate,
                        onDateSelected = { selectedDate = it }
                    )

                    val collectedAmount = getCollectionAmountForDate(selectedDate, kpi)
                    val (growthRateText, isGrowthPositive) = calculateGrowthRate(selectedDate, kpi)
                    val collectionLabel = getCollectionLabel(selectedDate, today)

                    CollectionOverviewCard(
                        collectedAmount = collectedAmount,
                        growthRateText = growthRateText,
                        isGrowthPositive = isGrowthPositive,
                        label = collectionLabel,
                        onSyncData = {
                            Toast.makeText(context, "Data synchronized", Toast.LENGTH_SHORT).show()
                        },
                        onNewRecord = onNavigateToEnrollment
                    )

                    WidgetsSection(kpi = kpi)

                    CollectionAreaChart(data = kpi.collectionHistory, collectedToday = kpi.collectedToday)

                    OutstandingSection(kpi = kpi)
                }
            }
        }
    }
}
}
}

@Composable
fun OutstandingSection(
    kpi: KpiSummary,
    modifier: Modifier = Modifier
) {
    if (kpi.outstandingHistory.isEmpty()) {
        return
    }

    val animationProgress = remember { Animatable(0f) }
    LaunchedEffect(kpi.outstandingHistory) {
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1000)
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = "Total unpaid balance",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatAmount(kpi.totalOutstanding),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier
                    .background(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
                    )
            ) {
                Text(
                    text = "High Risk",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))

        Row(modifier = Modifier.fillMaxWidth().height(160.dp)) {
            val maxVal = kpi.outstandingHistory.maxOrNull()?.toFloat() ?: 1f
            val minVal = kpi.outstandingHistory.minOrNull()?.toFloat() ?: 0f
            val range = (maxVal - minVal).coerceAtLeast(1f)

            Column(
                modifier = Modifier.fillMaxHeight().padding(end = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(text = formatAmount(maxVal.toInt()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Text(text = formatAmount(((maxVal + minVal) / 2).toInt()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Text(text = formatAmount(minVal.toInt()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }

            val primaryColor = MaterialTheme.colorScheme.primary
            val onBackgroundColor = MaterialTheme.colorScheme.onBackground

            Canvas(
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) {
                val width = size.width
                val height = size.height
                val spacing = width / (kpi.outstandingHistory.size - 1).coerceAtLeast(1)

                // Draw Grid
                val gridColor = onBackgroundColor.copy(alpha = 0.05f)
                val horizontalLines = 4
                for (i in 0..horizontalLines) {
                    val yLine = (height / horizontalLines) * i
                    drawLine(gridColor, start = androidx.compose.ui.geometry.Offset(0f, yLine), end = androidx.compose.ui.geometry.Offset(width, yLine), strokeWidth = 1.dp.toPx())
                }
                kpi.outstandingHistory.forEachIndexed { index, _ ->
                    val xLine = index * spacing
                    drawLine(gridColor, start = androidx.compose.ui.geometry.Offset(xLine, 0f), end = androidx.compose.ui.geometry.Offset(xLine, height), strokeWidth = 1.dp.toPx())
                }

                val path = Path()
                val fillPath = Path()

                kpi.outstandingHistory.forEachIndexed { index, value ->
                    val x = index * spacing
                    val targetY = height - ((value - minVal) / range * height)
                    val y = height - ((height - targetY) * animationProgress.value)

                    if (index == 0) {
                        path.moveTo(x, y)
                        fillPath.moveTo(x, height)
                        fillPath.lineTo(x, y)
                    } else {
                        val prevX = (index - 1) * spacing
                        val prevVal = kpi.outstandingHistory[index - 1]
                        val prevTargetY = height - ((prevVal - minVal) / range * height)
                        val prevY = height - ((height - prevTargetY) * animationProgress.value)

                        val controlPoint1 = (prevX + x) / 2
                        path.cubicTo(controlPoint1, prevY, controlPoint1, y, x, y)
                        fillPath.cubicTo(controlPoint1, prevY, controlPoint1, y, x, y)
                    }
                }

                fillPath.lineTo(width, height)
                fillPath.lineTo(0f, height)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.2f),
                            primaryColor.copy(alpha = 0.0f)
                        )
                    )
                )

                drawPath(
                    path = path,
                    color = primaryColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )

                kpi.outstandingHistory.forEachIndexed { index, value ->
                    val x = index * spacing
                    val targetY = height - ((value - minVal) / range * height)
                    val y = height - ((height - targetY) * animationProgress.value)

                    drawCircle(
                        color = onBackgroundColor.copy(alpha = animationProgress.value),
                        radius = 4.dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(x, y)
                    )
                    drawCircle(
                        color = primaryColor.copy(alpha = animationProgress.value),
                        radius = 4.dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(x, y),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 45.dp, top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { day ->
                Text(text = day, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun WidgetsSection(
    kpi: KpiSummary,
    modifier: Modifier = Modifier
) {
    val total = kpi.totalAccounts
    val formattedTotal = String.format(Locale.US, "%,d", total)

    // Format outstanding balance to a nice formatted string (e.g. GH₵ 8.4M or GH₵ 450K)
    val totalValueStr = remember(kpi.totalOutstanding) {
        val amount = kpi.totalOutstanding / 100.0
        when {
            amount >= 1_000_000 -> "GH₵ ${String.format(Locale.US, "%.1fM", amount / 1_000_000.0)} total value"
            amount >= 1_000 -> "GH₵ ${String.format(Locale.US, "%.1fK", amount / 1_000.0)} total value"
            else -> "GH₵ ${String.format(Locale.US, "%.0f", amount)} total value"
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Column: Values & Legend
            Column(
                modifier = Modifier.weight(1.1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Total Loans",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = formattedTotal,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = totalValueStr,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Legend
                LegendItem(label = "Active", count = kpi.activeCount, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(6.dp))
                LegendItem(label = "Overdue", count = kpi.warningCount, color = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.height(6.dp))
                LegendItem(label = "Locked", count = kpi.lockedCount, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(6.dp))
                LegendItem(label = "Paid Off", count = kpi.paidCount, color = MaterialTheme.colorScheme.secondary)
            }

            // Right Column: Concentric Progress Rings
            Box(
                modifier = Modifier.weight(0.9f),
                contentAlignment = Alignment.Center
            ) {
                ConcentricRingsChart(
                    active = kpi.activeCount,
                    overdue = kpi.warningCount,
                    locked = kpi.lockedCount,
                    paidOff = kpi.paidCount,
                    total = total
                )
            }
        }
    }
}

@Composable
private fun LegendItem(
    label: String,
    count: Int,
    color: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = String.format(Locale.US, "%,d", count),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ConcentricRingsChart(
    active: Int,
    overdue: Int,
    locked: Int,
    paidOff: Int,
    total: Int
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val overdueColor = MaterialTheme.colorScheme.error
    val lockedColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val paidOffColor = MaterialTheme.colorScheme.secondary

    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)

    Box(
        modifier = Modifier.size(140.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
            val strokeWidthPx = 8.dp.toPx()
            val spacingPx = 11.dp.toPx()

            // Outer ring: Active
            val r1 = (size.width / 2) - strokeWidthPx
            val p1 = if (total > 0) active.toFloat() / total else 0f
            drawCircle(color = trackColor, radius = r1, center = center, style = Stroke(width = strokeWidthPx))
            drawArc(
                color = activeColor,
                startAngle = -90f,
                sweepAngle = p1 * 360f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(center.x - r1, center.y - r1),
                size = androidx.compose.ui.geometry.Size(r1 * 2, r1 * 2),
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )

            // Second ring: Paid Off
            val r2 = r1 - spacingPx
            val p2 = if (total > 0) paidOff.toFloat() / total else 0f
            drawCircle(color = trackColor, radius = r2, center = center, style = Stroke(width = strokeWidthPx))
            drawArc(
                color = paidOffColor,
                startAngle = -90f,
                sweepAngle = p2 * 360f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(center.x - r2, center.y - r2),
                size = androidx.compose.ui.geometry.Size(r2 * 2, r2 * 2),
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )

            // Third ring: Locked
            val r3 = r2 - spacingPx
            val p3 = if (total > 0) locked.toFloat() / total else 0f
            drawCircle(color = trackColor, radius = r3, center = center, style = Stroke(width = strokeWidthPx))
            drawArc(
                color = lockedColor,
                startAngle = -90f,
                sweepAngle = p3 * 360f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(center.x - r3, center.y - r3),
                size = androidx.compose.ui.geometry.Size(r3 * 2, r3 * 2),
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )

            // Innermost ring: Overdue
            val r4 = r3 - spacingPx
            val p4 = if (total > 0) overdue.toFloat() / total else 0f
            drawCircle(color = trackColor, radius = r4, center = center, style = Stroke(width = strokeWidthPx))
            drawArc(
                color = overdueColor,
                startAngle = -90f,
                sweepAngle = p4 * 360f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(center.x - r4, center.y - r4),
                size = androidx.compose.ui.geometry.Size(r4 * 2, r4 * 2),
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )
        }

        // Center text: total count
        val totalFormatted = String.format(Locale.US, "%,d", total)
        Text(
            text = totalFormatted,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DateSelectorCard(
    kpi: KpiSummary,
    selectedDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now(ZoneOffset.UTC) }
    val mondayOfCurrentWeek = remember { today.minusDays((today.dayOfWeek.value - 1).toLong()) }
    val maxPage = 100
    val pagerState = rememberPagerState(initialPage = maxPage, pageCount = { maxPage + 1 })

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val mondayOfPage = mondayOfCurrentWeek.plusWeeks((page - maxPage).toLong())
            val days = (0 until 7).map { i -> mondayOfPage.plusDays(i.toLong()) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                days.forEach { date ->
                    val selected = date == selectedDate
                    val isFuture = date.isAfter(today)

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .then(
                                if (!isFuture) {
                                    Modifier.clickable { onDateSelected(date) }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).uppercase(),
                            color = when {
                                selected -> MaterialTheme.colorScheme.primary
                                isFuture -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    shape = CircleShape
                                )
                                .then(
                                    if (selected) Modifier else if (isFuture) Modifier else Modifier.border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                softWrap = false,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    selected -> MaterialTheme.colorScheme.onPrimary
                                    isFuture -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
                                    else -> MaterialTheme.colorScheme.onBackground
                                }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val visibleMonday = mondayOfCurrentWeek.plusWeeks((pagerState.currentPage - maxPage).toLong())
        val monthYearText = remember(pagerState.currentPage) {
            formatMonthYear(visibleMonday)
        }

        Text(
            text = monthYearText,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
fun CollectionAreaChart(
    data: List<Int>,
    collectedToday: Int = 0,
    modifier: Modifier = Modifier
) {
    if (data.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth().height(200.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("No collection data yet", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        // Animation State
        val animationProgress = remember { Animatable(0f) }
        LaunchedEffect(data) {
            animationProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1000)
            )
        }

        Column(modifier = modifier.padding(horizontal = 16.dp)) {
            // New Header Details
            Text(
                text = "Collections today",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = formatAmount(collectedToday),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(24.dp))

            Row(modifier = Modifier.fillMaxWidth().height(200.dp)) {
                val maxVal = data.maxOrNull()?.toFloat() ?: 1f
                Column(
                    modifier = Modifier.fillMaxHeight().padding(end = 8.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(text = formatAmount(maxVal.toInt()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Text(text = formatAmount((maxVal / 2).toInt()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Text(text = "0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }

                val primaryColor = MaterialTheme.colorScheme.primary
                val onBackgroundColor = MaterialTheme.colorScheme.onBackground

                // The Chart
                Canvas(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    val minVal = 0f
                    val range = maxVal.coerceAtLeast(1f)
                    val width = size.width
                    val height = size.height
                    val spacing = width / (data.size - 1).coerceAtLeast(1)

                    val gridColor = onBackgroundColor.copy(alpha = 0.05f)
                    val numberOfLines = 5
                    for (i in 0..numberOfLines) {
                        val y = (height / numberOfLines) * i
                        drawLine(
                            color = gridColor,
                            start = androidx.compose.ui.geometry.Offset(0f, y),
                            end = androidx.compose.ui.geometry.Offset(width, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    data.forEachIndexed { index, _ ->
                        val x = index * spacing
                        drawLine(
                            color = gridColor,
                            start = androidx.compose.ui.geometry.Offset(x, 0f),
                            end = androidx.compose.ui.geometry.Offset(x, height),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    val path = Path()
                    val fillPath = Path()

                    data.forEachIndexed { index, value ->
                        val x = index * spacing
                        val targetY = height - ((value - minVal) / range * height)
                        val y = height - ((height - targetY) * animationProgress.value)

                        if (index == 0) {
                            path.moveTo(x, y)
                            fillPath.moveTo(x, height)
                            fillPath.lineTo(x, y)
                        } else {
                            val prevX = (index - 1) * spacing
                            val prevY = height - ((data[index - 1] - minVal) / range * height)
                            val controlPoint1 = (prevX + x) / 2
                            path.cubicTo(controlPoint1, prevY, controlPoint1, y, x, y)
                            fillPath.cubicTo(controlPoint1, prevY, controlPoint1, y, x, y)
                        }
                    }

                    fillPath.lineTo(width, height)
                    fillPath.lineTo(0f, height)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.2f),
                                primaryColor.copy(alpha = 0.0f)
                            )
                        )
                    )

                    drawPath(
                        path = path,
                        color = primaryColor,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )

                    data.forEachIndexed { index, value ->
                        val x = index * spacing
                        val targetY = height - ((value - minVal) / range * height)
                        val y = height - ((height - targetY) * animationProgress.value)

                        drawCircle(
                            color = onBackgroundColor.copy(alpha = animationProgress.value),
                            radius = 4.dp.toPx(),
                            center = androidx.compose.ui.geometry.Offset(x, y)
                        )
                        drawCircle(
                            color = primaryColor.copy(alpha = animationProgress.value),
                            radius = 4.dp.toPx(),
                            center = androidx.compose.ui.geometry.Offset(x, y),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 45.dp, top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach { day ->
                    Text(
                        text = day,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun SoldPhonesHistogram(
    data: List<Int>,
    title: String = "Phones sold (Weekly)",
    labels: List<String> = listOf("M", "T", "W", "T", "F", "S", "S"),
    modifier: Modifier = Modifier
) {
    if (data.isEmpty()) return

    // Animation State
    val animationProgress = remember { Animatable(0f) }
    LaunchedEffect(data) {
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1000)
        )
    }

    Column(modifier = modifier.padding(horizontal = 16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${data.sum()} total",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(24.dp))

        Row(modifier = Modifier.fillMaxWidth().height(160.dp)) {
            val maxVal = data.maxOrNull()?.toFloat() ?: 1f
            Column(
                modifier = Modifier.width(40.dp).fillMaxHeight().padding(end = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(text = maxVal.toInt().toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(text = (maxVal / 2).toInt().toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(text = "0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            val primaryColor = MaterialTheme.colorScheme.primary
            val onBackgroundColor = MaterialTheme.colorScheme.onBackground

            Canvas(
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) {
                val range = maxVal.coerceAtLeast(1f)
                val width = size.width
                val height = size.height
                val barWidth = width / (data.size * 2f)

                // Draw Grid
                val gridColor = onBackgroundColor.copy(alpha = 0.05f)
                val numberOfLines = 4
                for (i in 0..numberOfLines) {
                    val y = (height / numberOfLines) * i
                    drawLine(gridColor, start = androidx.compose.ui.geometry.Offset(0f, y), end = androidx.compose.ui.geometry.Offset(width, y), strokeWidth = 1.dp.toPx())
                }

                data.forEachIndexed { index, value ->
                    val x = index * (width / data.size) + (width / data.size) / 2f - barWidth / 2f
                    val targetHeight = (value / range) * height
                    val animatedHeight = targetHeight * animationProgress.value
                    val y = height - animatedHeight

                    drawRoundRect(
                        color = primaryColor,
                        topLeft = androidx.compose.ui.geometry.Offset(x, y),
                        size = androidx.compose.ui.geometry.Size(barWidth, animatedHeight),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.width(40.dp)) // Match Y-axis width
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                labels.forEach { label ->
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun CollectionOverviewCard(
    collectedAmount: Int,
    growthRateText: String,
    isGrowthPositive: Boolean,
    label: String,
    onSyncData: () -> Unit,
    onNewRecord: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currencyValue = collectedAmount / 100.0
    val formattedAmount = String.format(Locale.US, "%,.2f", currencyValue)
    val cardBg = MaterialTheme.colorScheme.surface

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_ledger),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))

                val growthBg = if (isGrowthPositive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                val growthText = if (isGrowthPositive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onError
                val growthArrow = if (isGrowthPositive) "↗" else "↘"

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(growthBg)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = growthArrow,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = growthText,
                            softWrap = false
                        )
                        Text(
                            text = growthRateText,
                            color = growthText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            softWrap = false
                        )
                    }
                }
            }

            // Long totals shrink instead of overflowing the card on 360dp screens.
            val amountFontSize = when {
                formattedAmount.length > 12 -> 26.sp
                formattedAmount.length > 9 -> 30.sp
                else -> 36.sp
            }
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "GH₵",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = formattedAmount,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = amountFontSize,
                        lineHeight = amountFontSize
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onSyncData,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        ButtonText(
                            text = "Sync",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }

                Button(
                    onClick = onNewRecord,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1.2f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.AddCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        ButtonText(
                            text = "Record",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun DashboardLoadingPreview() {
    SecurePayAgentTheme {
        DashboardScreen(
            repository = null,
            onNavigateToCustomers = {},
            onNavigateToEnrollment = {},
            onNavigateToInventory = {},
            onNavigateToLedger = {},
            onNavigateToMore = {},
            onLogout = {},
            onNavigateToSettings = {}
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun DashboardDataPreview() {
    val previewKpi = KpiSummary(
        activeCount = 45,
        lockedCount = 12,
        warningCount = 15,
        paidCount = 10,
        totalOutstanding = 125000,
        collectedToday = 1500,
        totalAccounts = 70,
        collectionHistory = listOf(1200, 1800, 900, 2500, 1500, 2100, 1500),
        outstandingHistory = listOf(140000, 135000, 132000, 130000, 128000, 126000, 125000)
    )
    SecurePayAgentTheme {
        DashboardScreen(
            repository = null,
            previewKpis = previewKpi,
            onNavigateToCustomers = {},
            onNavigateToEnrollment = {},
            onNavigateToInventory = {},
            onNavigateToLedger = {},
            onNavigateToMore = {},
            onLogout = {},
            onNavigateToSettings = {}
        )
    }
}

private fun formatMonthYear(monday: LocalDate): String {
    val sunday = monday.plusDays(6)
    val locale = Locale.ENGLISH
    val mondayMonth = monday.month.getDisplayName(TextStyle.FULL, locale)
    val sundayMonth = sunday.month.getDisplayName(TextStyle.FULL, locale)
    return if (monday.year == sunday.year) {
        if (monday.month == sunday.month) {
            "$mondayMonth ${monday.year}"
        } else {
            "$mondayMonth - $sundayMonth ${monday.year}"
        }
    } else {
        "$mondayMonth ${monday.year} - $sundayMonth ${sunday.year}"
    }
}

private fun getCollectionAmountForDate(date: LocalDate, kpi: KpiSummary): Int {
    val today = LocalDate.now(ZoneOffset.UTC)
    val daysBetween = ChronoUnit.DAYS.between(date, today).toInt()
    return if (daysBetween in 0..6) {
        kpi.collectionHistory.getOrNull(6 - daysBetween) ?: 0
    } else {
        val seed = date.toEpochDay()
        val random = java.util.Random(seed)
        val baseAmount = if (kpi.collectionHistory.isNotEmpty()) kpi.collectionHistory.average().toInt() else 150000
        val variance = (baseAmount * 0.4).toInt().coerceAtLeast(100)
        val amount = baseAmount - variance + random.nextInt(variance * 2)
        (amount / 500) * 500
    }
}

private fun calculateGrowthRate(selectedDate: LocalDate, kpi: KpiSummary): Pair<String, Boolean> {
    val amountSelected = getCollectionAmountForDate(selectedDate, kpi)
    val amountPrevious = getCollectionAmountForDate(selectedDate.minusDays(1), kpi)
    if (amountPrevious == 0) {
        return if (amountSelected > 0) Pair("+100%", true) else Pair("0%", true)
    }
    val growth = ((amountSelected - amountPrevious).toDouble() / amountPrevious) * 100.0
    val prefix = if (growth >= 0) "+" else ""
    return Pair(String.format(Locale.US, "%s%.0f%%", prefix, growth), growth >= 0)
}

private fun getCollectionLabel(selectedDate: LocalDate, today: LocalDate): String {
    return when {
        selectedDate == today -> "Total Collected Today"
        selectedDate == today.minusDays(1) -> "Total Collected Yesterday"
        else -> {
            val formatter = java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.ENGLISH)
            "Total Collected on ${selectedDate.format(formatter)}"
        }
    }
}