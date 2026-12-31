@file:OptIn(ExperimentalMaterial3Api::class)

package app.wallettracker.ui.screens

import app.wallettracker.ui.label
import app.wallettracker.ui.allNames
import app.wallettracker.ui.theme.WShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Toll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.wallettracker.ui.subColor
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.wallettracker.R
import app.wallettracker.data.TxKind
import app.wallettracker.domain.Calc
import app.wallettracker.domain.FEES_ID
import app.wallettracker.domain.PeriodType
import app.wallettracker.domain.TxFilter
import app.wallettracker.domain.UNCATEGORIZED_ID
import app.wallettracker.ui.AppViewModel
import app.wallettracker.ui.BarChart
import app.wallettracker.ui.CategoryIcons
import app.wallettracker.ui.Dates
import app.wallettracker.ui.DonutChart
import app.wallettracker.ui.EmptyState
import app.wallettracker.ui.IconBadge
import app.wallettracker.ui.LabeledValue
import app.wallettracker.ui.MoneyText
import app.wallettracker.ui.SectionCard
import app.wallettracker.ui.tourTarget
import app.wallettracker.ui.SectionTitle
import app.wallettracker.ui.Sign
import app.wallettracker.ui.Slice
import app.wallettracker.ui.categoryLabel
import app.wallettracker.ui.theme.LocalExtraColors
import java.time.LocalDate

@Composable
fun ChartsScreen(
    vm: AppViewModel, onOpenFiltered: () -> Unit, onSummary: () -> Unit = {}, onOpenMap: (pin: Boolean) -> Unit = {}, onStoreCities: () -> Unit = {},
    onTrips: () -> Unit = {}, onOpenTrip: (Long) -> Unit = {}, onNewTrip: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val data by vm.data.collectAsState()
    val period by vm.chartPeriod.collectAsState()
    val currency = remember(data) { data.mainCurrency }
    val byCategory = remember(data, period) { Calc.spendingByCategory(data, period) }
    var openCategory by remember { mutableStateOf<Long?>(null) }
    val total = byCategory.sumOf { it.second }
    val series = remember(data, period) { Calc.spendingSeries(data, period) }
    val inPeriod = remember(data, period) { data.transactions.filter { period.contains(it.date) } }
    val inOut = remember(data, period) { Calc.inOut(data, inPeriod) }
    // As paid, per currency (the user's design: the purchase currency first, the main one small below).
    val asPaid = remember(data, period) { Calc.spendingByCategoryAsPaid(data, inPeriod) }
    val incomeCur = remember(data, period) { app.wallettracker.ui.perCurrency(inPeriod, { data.currencyOf(it) }) { Calc.income(it) }.filterValues { it != 0L } }
    val spentCur = remember(data, period) { app.wallettracker.ui.perCurrency(inPeriod, { data.currencyOf(it) }) { Calc.spending(it) }.filterValues { it != 0L } }
    val netCur = remember(incomeCur, spentCur) { (incomeCur.keys + spentCur.keys).associateWith { (incomeCur[it] ?: 0L) - (spentCur[it] ?: 0L) }.filterValues { it != 0L } }
    val extra = LocalExtraColors.current
    // How "Spending by category" shows its amounts (the user's wish, 11 Dec 2026): all in the main currency (the
    // default), all in another currency, or as paid. Converted amounts carry "≈". Only currencies with a rate.
    val chartCur by vm.chartCurrency.collectAsState()
    val otherCurrencies = remember(data, asPaid) {
        (data.moneyAccounts.map { it.currency } + asPaid.values.flatMap { it.keys })
            .distinct().filter { it != currency && data.fx.hasRate(it) }.take(3)
    }
    val mode = if (chartCur == AS_PAID || chartCur in otherCurrencies) chartCur else ""

    fun colorOf(id: Long): Color = when (id) {
        FEES_ID -> extra.transfer
        UNCATEGORIZED_ID -> Color(0xFF9E9E9E)
        else -> Color(data.categoryById[id]?.color ?: 0xFF9E9E9E.toInt())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.charts), fontWeight = FontWeight.SemiBold) },
                actions = {
                    androidx.compose.material3.TextButton(onClick = onSummary, modifier = Modifier.tourTarget("charts_summary")) {
                        Icon(androidx.compose.material.icons.Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.monthly_summary_short))
                    }
                    app.wallettracker.ui.HideButton(Modifier.padding(end = 8.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val types = listOf(
                    PeriodType.WEEK to R.string.period_week,
                    PeriodType.MONTH to R.string.period_month,
                    PeriodType.YEAR to R.string.period_year,
                    PeriodType.ALL to R.string.period_all,
                )
                Column(Modifier.tourTarget("charts_period")) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    types.forEachIndexed { i, (t, label) ->
                        SegmentedButton(
                            selected = period.type == t,
                            onClick = { vm.chartPeriod.value = period.copy(type = t, anchor = LocalDate.now()) },
                            shape = SegmentedButtonDefaults.itemShape(i, types.size, WShape.segment),
                        ) { Text(stringResource(label), maxLines = 1) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val arrows = period.type != PeriodType.ALL
                    IconButton(onClick = { vm.chartPeriod.value = period.shift(-1) }, enabled = arrows) {
                        if (arrows) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.previous))
                    }
                    Text(
                        Dates.periodLabel(ctx, period),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    val canNext = arrows && !period.isCurrentOrFuture()
                    IconButton(onClick = { vm.chartPeriod.value = period.shift(1) }, enabled = canNext) {
                        if (arrows) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.next))
                    }
                }
                }
            }

            item {
                SectionCard(Modifier.tourTarget("charts_totals")) {
                    Row(Modifier.fillMaxWidth()) {
                        app.wallettracker.ui.LabeledTotal(stringResource(R.string.income), incomeCur, data, extra.income, Modifier.weight(1f))
                        app.wallettracker.ui.LabeledTotal(stringResource(R.string.spent), spentCur, data, extra.expense, Modifier.weight(1f))
                        app.wallettracker.ui.LabeledTotal(
                            stringResource(R.string.net), netCur, data,
                            if (inOut.net >= 0) extra.income else extra.expense, Modifier.weight(1f),
                            sign = if (inOut.net > 0) Sign.PLUS else Sign.NONE,
                        )
                    }
                }
            }

            item {
                SectionCard {
                    // Which currency the card is in: a small menu by the title (the user's wish, 11 Dec 2026:
                    // "a dropdown menu, much smaller… it's just a symbol"), not a full row of buttons.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(stringResource(R.string.spending_by_category), Modifier.weight(1f))
                        if (byCategory.isNotEmpty() && otherCurrencies.isNotEmpty()) {
                            CurrencyMenu(mode, listOf("") + otherCurrencies + AS_PAID, currency) { vm.setChartCurrency(it) }
                        }
                    }
                    if (byCategory.isEmpty()) {
                        EmptyState(Icons.Rounded.PieChart, stringResource(R.string.no_spending))
                    } else {
                        Spacer(Modifier.height(20.dp))
                        // Re-key so the donut animates again when the period changes.
                        key(period) {
                            DonutChart(
                                byCategory.map { (id, v) -> Slice(v.toFloat(), colorOf(id)) },
                                Modifier.size(200.dp).align(Alignment.CenterHorizontally).tourTarget("charts_donut"),
                                thickness = 26.dp,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.spent), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    // The total in the chosen currency (as paid: in the main one, as the slices are).
                                    val all = remember(asPaid) {
                                        val m = LinkedHashMap<String, Long>()
                                        asPaid.values.forEach { p -> p.forEach { (c, a) -> m[c] = (m[c] ?: 0L) + a } }
                                        m
                                    }
                                    ChartAmount(all, if (mode == AS_PAID) "" else mode, data, MaterialTheme.typography.titleLarge, FontWeight.Bold, shrinkIfLong = true)
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        byCategory.forEach { (id, v) ->
                            val icon = when (id) {
                                FEES_ID -> Icons.Rounded.Toll
                                else -> CategoryIcons.get(data.categoryById[id]?.icon)
                            }
                            val openList = {
                                val from = period.start?.toEpochDay()
                                val to = period.end?.toEpochDay()
                                vm.filter.value = when (id) {
                                    FEES_ID -> TxFilter(categories = setOf(FEES_ID), from = from, to = to)
                                    UNCATEGORIZED_ID -> TxFilter(kinds = setOf(TxKind.EXPENSE), from = from, to = to)
                                    else -> TxFilter(categories = setOf(id), from = from, to = to)
                                }
                                onOpenFiltered()
                            }
                            // Tapping a category with sub-categories shows how it splits; otherwise it opens its entries.
                            val hasSubs = id > 0 && data.subsOf(id).isNotEmpty()
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(WShape.field)
                                    // Expenses with no category have no filter of their own: nothing to open.
                                    .clickable(enabled = id != UNCATEGORIZED_ID) { if (hasSubs) openCategory = if (openCategory == id) null else id else openList() }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconBadge(icon, colorOf(id), size = 36.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(categoryLabel(ctx, data, id), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${(v * 100 / total.coerceAtLeast(1))}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(12.dp))
                                ChartAmount(asPaid[id] ?: mapOf(currency to v), mode, data, MaterialTheme.typography.bodyLarge, FontWeight.Medium)
                                if (hasSubs) {
                                    Icon(
                                        if (openCategory == id) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            AnimatedVisibility(hasSubs && openCategory == id) {
                                val parts = remember(data, period, id) { Calc.spendingBySubcategory(data, period, id) }
                                val partsPaid = remember(data, period, id) { Calc.spendingBySubcategoryAsPaid(data, period, id) }
                                Column(Modifier.padding(start = 52.dp, end = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    parts.forEach { (subId, sv) ->
                                        Column {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    subId?.let { data.subcategoryById[it] }?.label(ctx) ?: stringResource(R.string.no_subcategory),
                                                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                )
                                                ChartAmount(partsPaid[subId] ?: mapOf(currency to sv), mode, data, MaterialTheme.typography.bodyMedium, null)
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            LinearProgressIndicator(
                                                progress = { sv.toFloat() / v.coerceAtLeast(1) },
                                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                                color = subId?.let { data.subcategoryById[it] }?.let { subColor(it, data) } ?: colorOf(id),
                                                strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
                                            )
                                        }
                                    }
                                    TextButton(onClick = openList) { Text(stringResource(R.string.see_entries)) }
                                }
                            }
                        }
                        // What "≈" means, only when something on the card was converted.
                        val target = if (mode == AS_PAID) null else mode.ifEmpty { currency }
                        if (target != null && asPaid.values.any { p -> p.any { (c, a) -> a != 0L && c != target } }) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.chart_converted_note),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                }
            }

            // Money with people (sent to / received from), when there is any in the period (14 Dec 2026).
            item { PeopleCard(vm, data, period, onOpenFiltered) }

            item {
                SectionCard {
                    SectionTitle(stringResource(R.string.spending_over_time))
                    Spacer(Modifier.height(16.dp))
                    val (size, buckets) = series
                    val today = LocalDate.now()
                    val labels = buckets.map { b ->
                        when (size) {
                            Calc.BucketSize.DAY ->
                                if (period.type == PeriodType.WEEK) Dates.narrowDay(b.start) else b.start.dayOfMonth.toString()
                            Calc.BucketSize.MONTH ->
                                if (period.type == PeriodType.YEAR) Dates.narrowMonth(b.start) else Dates.shortMonth(b.start)
                            Calc.BucketSize.YEAR -> b.start.year.toString()
                        }
                    }
                    val highlight = buckets.indexOfFirst { !today.isBefore(it.start) && !today.isAfter(it.end) }.takeIf { it >= 0 }
                    key(period) {
                        BarChart(buckets.map { it.value }, labels, Modifier.fillMaxWidth().height(180.dp).tourTarget("charts_bars"), highlight)
                    }
                    if (buckets.isNotEmpty()) {
                        // The current week, month or year: the days so far, as in the monthly summary (not the ones still to come).
                        val avg = buckets.sumOf { it.value } / buckets.count { !it.start.isAfter(today) }.coerceAtLeast(1)
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(
                                    when (size) {
                                        Calc.BucketSize.DAY -> R.string.avg_per_day
                                        Calc.BucketSize.MONTH -> R.string.avg_per_month
                                        Calc.BucketSize.YEAR -> R.string.avg_per_year
                                    }
                                ),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            MoneyText(avg, currency, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // Where the money was spent: the world map with the cities of the period.
            item { SpendingMapCard(vm, data, period, onOpenMap, onOpenFiltered, onStoreCities) }

            // The trips of the period (Viaggi was a tab until 6 Dec 2026; the user put it here).
            item { TripsChartCard(data, period, onAll = onTrips, onOpen = onOpenTrip, onNew = onNewTrip) }
        }
    }
}

/** "Spending by category" shown as paid: each currency with its own amount (stored in Prefs as "*"). */
private const val AS_PAID = "*"

/**
 * An amount of the category card: as paid (each currency, the main total big when mixed), or all in one
 * currency ([mode] "" = the main one), with "≈" when any of it was converted.
 */
@Composable
private fun ChartAmount(
    paid: Map<String, Long>, mode: String, data: app.wallettracker.data.AppData, style: androidx.compose.ui.text.TextStyle, fontWeight: FontWeight?,
    /** Inside the donut: a long amount ("≈ 12.314,52 BRL") gets smaller so it stays inside the ring. */
    shrinkIfLong: Boolean = false,
) {
    if (mode == AS_PAID) {
        app.wallettracker.ui.MixedTotal(paid, data, style = style, fontWeight = fontWeight)
        return
    }
    val target = mode.ifEmpty { data.mainCurrency }
    val (v, converted) = Calc.inCurrency(data, paid, target)
    val text = (if (converted) "≈ " else "") + app.wallettracker.ui.formatMoney(v, target, app.wallettracker.ui.theme.LocalPrivacy.current)
    val scale = if (!shrinkIfLong || text.length <= 11) 1f else if (text.length <= 14) 0.8f else 0.68f
    Text(text, style = if (scale == 1f) style else style.copy(fontSize = style.fontSize * scale), fontWeight = fontWeight, maxLines = 1)
}

/**
 * The currency of "Spending by category": a small pill with the symbol and ▾ ("€ ▾"), opening a short list:
 * all in the main currency, all in another one, or as paid.
 */
@Composable
private fun CurrencyMenu(mode: String, modes: List<String>, main: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val symbols = modes.filter { it != AS_PAID }.map { app.wallettracker.domain.Money.symbol(it.ifEmpty { main }) }
    fun symbolOf(m: String) = when (m) {
        AS_PAID -> if (symbols.size <= 2) symbols.joinToString(" + ") else null
        else -> app.wallettracker.domain.Money.symbol(m.ifEmpty { main })
    }
    val currencyName = { code: String -> runCatching { java.util.Currency.getInstance(code).getDisplayName(java.util.Locale.getDefault()) }.getOrDefault(code) }
    val desc = stringResource(R.string.chart_currency_label)
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.Surface(
            onClick = { open = true },
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.semantics { contentDescription = desc },
        ) {
            Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(symbolOf(mode) ?: stringResource(R.string.chart_as_paid), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            modes.forEach { m ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Column {
                            Text(if (m == AS_PAID) stringResource(R.string.chart_as_paid) else symbolOf(m).orEmpty(), fontWeight = FontWeight.SemiBold)
                            Text(
                                if (m == AS_PAID) stringResource(R.string.chart_as_paid_desc) else stringResource(R.string.chart_all_in, currencyName(m.ifEmpty { main })),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    leadingIcon = {
                        if (m == mode) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                        else Spacer(Modifier.size(24.dp))
                    },
                    onClick = { onPick(m); open = false },
                )
            }
        }
    }
}

/**
 * "Persone": how much went to and came from each person in the period (the user's wish, 14 Dec 2026), biggest first:
 * entries with that person ("Inviato a / Ricevuto da") and repayments of credits and debts. Tapping one opens their
 * entries. Not shown when there's nothing with people in the period.
 */
@Composable
private fun PeopleCard(vm: AppViewModel, data: app.wallettracker.data.AppData, period: app.wallettracker.domain.Period, onOpenFiltered: () -> Unit) {
    val money = remember(data, period) { Calc.moneyByPerson(data, data.transactions.filter { period.contains(it.date) }) }
    if (money.isEmpty()) return
    val extra = LocalExtraColors.current
    SectionCard {
        SectionTitle(stringResource(R.string.people_title))
        Spacer(Modifier.height(8.dp))
        money.forEach { m ->
            val person = data.personById[m.personId] ?: return@forEach
            Row(
                Modifier.fillMaxWidth().clip(WShape.field).clickable {
                    vm.filter.value = TxFilter(people = setOf(m.personId), from = period.start?.toEpochDay(), to = period.end?.toEpochDay())
                    onOpenFiltered()
                }.padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PersonBadge(person.name, null, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(person.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        androidx.compose.ui.res.pluralStringResource(R.plurals.map_entries, m.entries, m.entries),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (m.sentPaid.isNotEmpty()) PersonAmount(stringResource(R.string.people_sent), m.sentPaid, data, extra.expense)
                    if (m.receivedPaid.isNotEmpty()) PersonAmount(stringResource(R.string.people_received), m.receivedPaid, data, extra.income)
                }
            }
        }
    }
}

/** "Inviati 120,00 €" (as paid; mixed currencies: the main-currency total and each one). */
@Composable
private fun PersonAmount(label: String, paid: Map<String, Long>, data: app.wallettracker.data.AppData, color: Color) {
    Row(verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(8.dp))
        app.wallettracker.ui.MixedTotal(paid, data, style = MaterialTheme.typography.bodyMedium, color = color, fontWeight = FontWeight.Medium)
    }
}