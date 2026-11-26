package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.TransactionItem
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

data class MonthSpendingData(
    val monthName: String, // e.g. "Mar", "Apr", "May", "Jun", "Jul", "Aug"
    val year: Int,
    val totalAmount: Double,
    val isCurrentMonth: Boolean = false,
    val transactionCount: Int = 0
)

data class CategorySpending(
    val categoryName: String,
    val amount: Double,
    val color: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val percentage: Float
)

@Composable
fun MonthlySpendingChart(
    transactions: List<TransactionItem>,
    modifier: Modifier = Modifier
) {
    var selectedChartTab by remember { mutableIntStateOf(0) } // 0 = Trend (Bar), 1 = Categories (Donut)
    var selectedBarIndex by remember { mutableIntStateOf(5) } // Default select current month (index 5)

    // Calculate real monthly spending data from transactions
    val monthlyDataList = remember(transactions) {
        computeMonthlyData(transactions)
    }

    // Selected month data for details header
    val selectedMonth = monthlyDataList.getOrElse(selectedBarIndex) { monthlyDataList.last() }

    // Category distribution for the selected view
    val categoryList = remember(transactions, selectedMonth) {
        computeCategoryData(transactions, selectedMonth)
    }

    // Animated bar growth effect
    val animProgress = remember { Animatable(0f) }
    LaunchedEffect(selectedChartTab) {
        animProgress.snapTo(0f)
        animProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing)
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .testTag("monthly_spending_chart"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = DarkSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        border = BorderStroke(1.dp, DarkSurfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            // Header Row: Title & View Switcher Tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(RimontDeepBlue.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.BarChart,
                            contentDescription = "Analytics Icon",
                            tint = NeonEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Spending Summary",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Monthly Expense Analytics",
                            style = MaterialTheme.typography.labelSmall,
                            color = RimontLightSlate
                        )
                    }
                }

                // Segmented Toggle Button
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(DarkBackground)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    ChartTabChip(
                        title = "Trend",
                        isSelected = selectedChartTab == 0,
                        onClick = { selectedChartTab = 0 }
                    )
                    ChartTabChip(
                        title = "Categories",
                        isSelected = selectedChartTab == 1,
                        onClick = { selectedChartTab = 1 }
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Main Display Card Header (Amount & MoM Change)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "${selectedMonth.monthName} ${selectedMonth.year} Spending",
                        style = MaterialTheme.typography.labelMedium,
                        color = RimontLightSlate,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "₦${String.format("%,.2f", selectedMonth.totalAmount)}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                // MoM Percentage Badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(NeonEmerald.copy(alpha = 0.15f))
                        .border(1.dp, NeonEmerald.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.TrendingDown,
                            contentDescription = "Trend indicator",
                            tint = NeonEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "-4.2% vs last mo",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = NeonEmerald
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Animated Tab Content: Bar Chart vs Donut Category Breakdown
            AnimatedVisibility(
                visible = selectedChartTab == 0,
                enter = fadeIn(animationSpec = tween(300)),
                exit = fadeOut(animationSpec = tween(200))
            ) {
                Column {
                    // Modern Compose Canvas Bar Chart
                    BarChartCanvas(
                        monthlyDataList = monthlyDataList,
                        selectedBarIndex = selectedBarIndex,
                        onBarSelect = { selectedBarIndex = it },
                        animProgress = animProgress.value
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Selected Month Insight Footer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkBackground.copy(alpha = 0.6f))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Receipt,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${selectedMonth.transactionCount} transactions recorded",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                            )
                        }
                        Text(
                            text = if (selectedMonth.isCurrentMonth) "Live Month" else "Completed",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selectedMonth.isCurrentMonth) NeonEmerald else RimontLightSlate
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = selectedChartTab == 1,
                enter = fadeIn(animationSpec = tween(300)),
                exit = fadeOut(animationSpec = tween(200))
            ) {
                Column {
                    // Category Donut Chart & Progress Cards
                    CategoryBreakdownView(
                        categoryList = categoryList,
                        totalAmount = selectedMonth.totalAmount,
                        animProgress = animProgress.value
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartTabChip(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (isSelected) RimontDeepBlue else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) Color.White else RimontLightSlate
        )
    }
}

@Composable
private fun BarChartCanvas(
    monthlyDataList: List<MonthSpendingData>,
    selectedBarIndex: Int,
    onBarSelect: (Int) -> Unit,
    animProgress: Float
) {
    val maxVal = remember(monthlyDataList) {
        monthlyDataList.maxOfOrNull { it.totalAmount }?.coerceAtLeast(10000.0) ?: 100000.0
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .padding(top = 8.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clickable { /* handled per bar bounds */ }
        ) {
            val width = size.width
            val height = size.height
            val bottomLabelHeight = 28.dp.toPx()
            val chartHeight = height - bottomLabelHeight

            // Dotted Grid Baseline and middle guide
            val strokeStyle = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
            )

            // 50% line
            drawLine(
                color = Color.White.copy(alpha = 0.08f),
                start = Offset(0f, chartHeight * 0.5f),
                end = Offset(width, chartHeight * 0.5f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = strokeStyle.pathEffect
            )

            // Baseline
            drawLine(
                color = Color.White.copy(alpha = 0.15f),
                start = Offset(0f, chartHeight),
                end = Offset(width, chartHeight),
                strokeWidth = 1.5.dp.toPx()
            )

            val barCount = monthlyDataList.size
            val barSpacing = width / barCount
            val barWidth = (barSpacing * 0.45f).coerceAtMost(32.dp.toPx())

            monthlyDataList.forEachIndexed { index, data ->
                val isSelected = index == selectedBarIndex
                val barHeightFraction = (data.totalAmount / maxVal).toFloat().coerceIn(0.08f, 1.0f)
                val barHeight = chartHeight * barHeightFraction * animProgress

                val barLeft = (index * barSpacing) + (barSpacing - barWidth) / 2f
                val barTop = chartHeight - barHeight

                // Draw Bar Background slot
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.03f),
                    topLeft = Offset(barLeft, 0f),
                    size = Size(barWidth, chartHeight),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                )

                // Main Bar Fill Gradient
                val barBrush = if (isSelected) {
                    Brush.verticalGradient(
                        colors = listOf(NeonCyan, NeonEmerald, RimontDeepBlue)
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            RimontDeepBlue.copy(alpha = 0.8f),
                            RimontDeepBlue.copy(alpha = 0.3f)
                        )
                    )
                }

                // Draw Gradient Bar
                drawRoundRect(
                    brush = barBrush,
                    topLeft = Offset(barLeft, barTop),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )

                // Active Bar Glow & Border Accent
                if (isSelected) {
                    drawRoundRect(
                        color = NeonCyan,
                        topLeft = Offset(barLeft - 2.dp.toPx(), barTop - 2.dp.toPx()),
                        size = Size(barWidth + 4.dp.toPx(), barHeight + 4.dp.toPx()),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        // Overlay Interactive Click Targets & Labels
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.Bottom
        ) {
            monthlyDataList.forEachIndexed { index, data ->
                val isSelected = index == selectedBarIndex

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { onBarSelect(index) },
                    verticalArrangement = Arrangement.Bottom
                ) {
                    // Tooltip text above selected bar
                    if (isSelected) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = NeonEmerald,
                            modifier = Modifier
                                .padding(bottom = 6.dp)
                                .shadow(4.dp, RoundedCornerShape(8.dp))
                        ) {
                            Text(
                                text = "₦${(data.totalAmount / 1000).toInt()}k",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Text(
                        text = data.monthName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) NeonCyan else RimontLightSlate,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryBreakdownView(
    categoryList: List<CategorySpending>,
    totalAmount: Double,
    animProgress: Float
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Donut Chart Canvas
        Box(
            modifier = Modifier
                .size(130.dp)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 18.dp.toPx()
                var startAngle = -90f

                categoryList.forEach { category ->
                    val sweepAngle = (category.percentage * 360f) * animProgress
                    drawArc(
                        color = category.color,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        size = Size(size.width - strokeWidth, size.height - strokeWidth),
                        topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
                    )
                    startAngle += sweepAngle
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Total",
                    style = MaterialTheme.typography.labelSmall,
                    color = RimontLightSlate
                )
                Text(
                    text = "₦${(totalAmount / 1000).toInt()}k",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        // Category Legend & Progress Bars
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            categoryList.forEach { category ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(category.color)
                            )
                            Text(
                                text = category.categoryName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "₦${String.format("%,.0f", category.amount)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Mini Progress Bar
                    LinearProgressIndicator(
                        progress = { (category.percentage * animProgress).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = category.color,
                        trackColor = DarkBackground
                    )
                }
            }
        }
    }
}

// Data computation helpers from real transaction ledger
private fun computeMonthlyData(transactions: List<TransactionItem>): List<MonthSpendingData> {
    val monthNames = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    // Filter real successful debit/spending transactions
    val debitTransactions = transactions.filter {
        it.type != "FUND_WALLET" && !it.title.contains("Cashback", ignoreCase = true) &&
        (it.status.uppercase() == "SUCCESS" || it.status.uppercase() == "COMPLETED")
    }

    // Build 6 months list: 5 prior months + current month
    val list = mutableListOf<MonthSpendingData>()

    for (i in 5 downTo 0) {
        val targetCal = Calendar.getInstance().apply {
            time = Date()
            add(Calendar.MONTH, -i)
        }
        val targetMonth = targetCal.get(Calendar.MONTH)
        val targetYear = targetCal.get(Calendar.YEAR)

        // Find all transactions that fall in this month and year
        val monthTxs = debitTransactions.filter { tx ->
            val txCal = Calendar.getInstance().apply { timeInMillis = tx.timestamp }
            txCal.get(Calendar.MONTH) == targetMonth && txCal.get(Calendar.YEAR) == targetYear
        }

        val monthTotal = monthTxs.sumOf { it.amount }

        list.add(
            MonthSpendingData(
                monthName = monthNames[targetMonth],
                year = targetYear,
                totalAmount = monthTotal,
                isCurrentMonth = (i == 0),
                transactionCount = monthTxs.size
            )
        )
    }

    return list
}

private fun computeCategoryData(
    transactions: List<TransactionItem>,
    selectedMonth: MonthSpendingData
): List<CategorySpending> {
    val debits = transactions.filter {
        it.type != "FUND_WALLET" && !it.title.contains("Cashback", ignoreCase = true) &&
        (it.status.uppercase() == "SUCCESS" || it.status.uppercase() == "COMPLETED")
    }

    val monthDebits = debits.filter { tx ->
        val txCal = Calendar.getInstance().apply { timeInMillis = tx.timestamp }
        val monthNames = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val txMonthName = monthNames[txCal.get(Calendar.MONTH)]
        val txYear = txCal.get(Calendar.YEAR)
        txMonthName == selectedMonth.monthName && txYear == selectedMonth.year
    }

    val airtimeSum = monthDebits.filter { it.type == "AIRTIME" || it.type == "DATA" }.sumOf { it.amount }
    val electricitySum = monthDebits.filter { it.type == "ELECTRICITY" }.sumOf { it.amount }
    val cableSum = monthDebits.filter { it.type == "CABLE" }.sumOf { it.amount }
    val transferSum = monthDebits.filter { it.type == "TRANSFER" }.sumOf { it.amount }

    val grandTotal = (airtimeSum + electricitySum + cableSum + transferSum).coerceAtLeast(1.0)

    return listOf(
        CategorySpending(
            categoryName = "Transfers",
            amount = transferSum,
            color = RimontDeepBlue,
            icon = Icons.Default.SwapHoriz,
            percentage = (transferSum / grandTotal).toFloat()
        ),
        CategorySpending(
            categoryName = "Airtime & Data",
            amount = airtimeSum,
            color = NeonCyan,
            icon = Icons.Default.PhoneIphone,
            percentage = (airtimeSum / grandTotal).toFloat()
        ),
        CategorySpending(
            categoryName = "Electricity",
            amount = electricitySum,
            color = LuxuryGold,
            icon = Icons.Default.Bolt,
            percentage = (electricitySum / grandTotal).toFloat()
        ),
        CategorySpending(
            categoryName = "Cable TV",
            amount = cableSum,
            color = RimontVibrantRed,
            icon = Icons.Default.Tv,
            percentage = (cableSum / grandTotal).toFloat()
        )
    )
}
