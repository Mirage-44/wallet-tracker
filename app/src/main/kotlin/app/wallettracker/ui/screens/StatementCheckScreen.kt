@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.wallettracker.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.wallettracker.R
import app.wallettracker.data.AppData
import app.wallettracker.data.Txn
import app.wallettracker.domain.Money
import app.wallettracker.domain.ImportPlanner
import app.wallettracker.domain.StatementCheck
import app.wallettracker.ui.AppViewModel
import app.wallettracker.ui.ColorDot
import app.wallettracker.ui.Dates
import app.wallettracker.ui.MoneyField
import app.wallettracker.ui.MoneyText
import app.wallettracker.ui.SectionCard
import app.wallettracker.ui.Sign
import app.wallettracker.ui.TxRow
import app.wallettracker.ui.theme.LocalExtraColors
import app.wallettracker.ui.theme.WShape

/**
 * "Does the app match the bank?" (the user's request, 5 Dec 2026): for one account and one statement, the bank's
 * balance next to the app's, and where every cent of the difference comes from (31 Dec 2026):
 * lines missing in the app (added in one go, through the usual review), amounts that differ, entries the
 * bank doesn't show, and amounts the bank counts without listing them.
 */
@Composable
fun StatementCheckContent(vm: AppViewModel, data: AppData, s: AppViewModel.ImportSession, modifier: Modifier, onOpenTx: (Long) -> Unit) {
    val extra = LocalExtraColors.current
    val account = data.accountById[s.plan.accountId]
    val currency = account?.currency ?: data.mainCurrency
    // The bank's balance, when the file doesn't have it: typed by the user (optional).
    var bankText by rememberSaveable(s.plan.accountId) { mutableStateOf("") }
    val typed = if (s.plan.closingBalance == null) Money.parseSigned(bankText)?.takeIf { bankText.isNotBlank() } else null
    // Worked out in the background (a long statement takes a moment); until then the last result stays.
    val check = androidx.compose.runtime.produceState<app.wallettracker.domain.StatementCheck?>(null, data, s, typed) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { vm.statementCheck(typed) }
    }.value ?: return
    var showAllMissing by remember { mutableStateOf(false) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Which account, which days.
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AccountBalance, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.import_file_kind, s.statement.format), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            Dates.short(check.from) + " – " + Dates.short(check.to) + " · " + pluralStringResource(R.plurals.check_lines, check.lines, check.lines),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                PdfUnexplained(s.statement, currency)
                if (check.older > 0 && account != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        app.wallettracker.ui.elide(pluralStringResource(R.plurals.check_older, check.older, check.older, Dates.short(check.firstDay))),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.check_account), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    data.moneyAccounts.forEach { a ->
                        FilterChip(selected = a.id == s.plan.accountId, onClick = { vm.setImportAccount(a.id) }, label = { Text(a.name) }, leadingIcon = { ColorDot(Color(a.color)) })
                    }
                }
            }
        }

        // The answer: does it match?
        item {
            SectionCard(Modifier.animateContentSize()) {
                val diff = check.difference
                val (icon, tint, title) = when {
                    check.allGood -> Triple(Icons.Rounded.CheckCircle, extra.income, stringResource(R.string.check_all_good))
                    diff == null && check.missing.isEmpty() -> Triple(Icons.Rounded.HelpOutline, MaterialTheme.colorScheme.primary, stringResource(R.string.check_nothing_missing))
                    else -> Triple(Icons.Rounded.ErrorOutline, extra.expense, stringResource(R.string.check_not_matching))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(pluralStringResource(R.plurals.check_found_n, check.found, check.found, check.lines), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Spacer(Modifier.height(10.dp))
                BalanceLine(app.wallettracker.ui.elide(stringResource(R.string.check_bank_at, Dates.short(check.to))), check.bank, currency)
                BalanceLine(app.wallettracker.ui.elide(stringResource(R.string.check_app_at, Dates.short(check.to))), check.appAtEnd, currency)
                if (diff != null) BalanceLine(stringResource(R.string.check_difference), diff, currency, if (diff == 0L) extra.income else extra.expense, bold = true)
                if (s.plan.closingBalance == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.check_bank_missing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    MoneyField(
                        bankText, { v -> if (Money.isValidSignedInput(v)) bankText = v },
                        label = { Text(app.wallettracker.ui.elide(stringResource(R.string.check_bank_type, Dates.short(check.to)))) },
                        suffix = { Text(Money.symbol(currency)) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (diff != null && (diff != 0L || check.parts.isNotEmpty())) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.check_parts), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    check.parts.forEach { (part, cents) -> PartLine(part, check, cents, currency) }
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.check_parts_whole), style = MaterialTheme.typography.bodySmall, color = extra.income, fontWeight = FontWeight.Medium)
                }
                if (check.missing.isNotEmpty() && check.afterAdding == 0L) {
                    Spacer(Modifier.height(10.dp))
                    Text(pluralStringResource(R.plurals.check_explained_n, check.missing.size, check.missing.size), style = MaterialTheme.typography.bodyMedium, color = extra.income, fontWeight = FontWeight.Medium)
                }
                if (check.counted.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        pluralStringResource(R.plurals.check_counted, check.counted.size, check.counted.size),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // The bank counts an amount it doesn't list yet, and one of the last entries is almost it: this is where to look.
        check.likely?.let { l ->
            item {
                val privacy = app.wallettracker.ui.theme.LocalPrivacy.current
                val t = l.entries.first()
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(orange.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Search, null, tint = orange) }
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.check_likely_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        MoneyText(l.difference, currency, fontWeight = FontWeight.Bold, color = if (l.difference < 0) extra.expense else extra.income, sign = if (l.difference > 0) Sign.PLUS else Sign.NONE)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.check_likely_text, app.wallettracker.ui.formatMoney(kotlin.math.abs(l.bank), currency, privacy), app.wallettracker.ui.formatMoney(kotlin.math.abs(l.app), currency, privacy)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    DatedEntry(t, data) { onOpenTx(t.id) }
                    BankAndApp(l, currency)
                }
            }
        }

        // The same movement, with another amount.
        if (check.different.isNotEmpty()) {
            item {
                SectionCard {
                    Text(stringResource(R.string.check_different_title, check.different.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.check_different_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    check.different.forEach { x ->
                        Spacer(Modifier.height(6.dp))
                        x.entries.forEach { t -> DatedEntry(t, data) { onOpenTx(t.id) } }
                        BankAndApp(x, currency)
                    }
                }
            }
        }

        // An amount nothing explains: what it can be, with the day and the balance to look at.
        check.rest?.let { r ->
            item {
                val privacy = app.wallettracker.ui.theme.LocalPrivacy.current
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.check_rest_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        MoneyText(r.amount, currency, fontWeight = FontWeight.Bold, color = if (r.amount < 0) extra.expense else extra.income, sign = if (r.amount > 0) Sign.PLUS else Sign.NONE)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(app.wallettracker.ui.elide(stringResource(R.string.check_rest_text, Dates.short(r.day), app.wallettracker.ui.formatMoney(r.app, currency, privacy))), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // What the bank shows and the app doesn't.
        if (check.missing.isNotEmpty()) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.check_missing_title, check.missing.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.check_missing_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        MoneyText(check.missingEffect, currency, fontWeight = FontWeight.SemiBold, color = if (check.missingEffect < 0) extra.expense else extra.income,
                            sign = if (check.missingEffect > 0) Sign.PLUS else Sign.NONE)
                    }
                    Spacer(Modifier.height(8.dp))
                    val shown = if (showAllMissing) check.missing else check.missing.take(6)
                    shown.forEach { l ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(Dates.short(l.line.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.width(88.dp))
                            Text(l.note.ifBlank { l.line.description }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                            MoneyText(l.line.amount, currency, color = if (l.line.amount < 0) extra.expense else extra.income, sign = if (l.line.amount > 0) Sign.PLUS else Sign.NONE)
                        }
                    }
                    if (check.missing.size > shown.size) {
                        androidx.compose.material3.TextButton(onClick = { showAllMissing = true }) { Text(stringResource(R.string.check_show_all, check.missing.size)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { vm.addMissingFromCheck(check.missing) }, enabled = check.accountId == s.plan.accountId, modifier = Modifier.fillMaxWidth().height(52.dp), shape = WShape.button) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                        Text(pluralStringResource(R.plurals.check_add_missing, check.missing.size, check.missing.size), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Lines an earlier import put aside.
        if (check.waiting.isNotEmpty()) {
            item {
                SectionCard {
                    Text(stringResource(R.string.check_waiting_title, check.waiting.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.check_waiting_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    check.waiting.forEach { l ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(Dates.short(l.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.width(88.dp))
                            Text(ImportPlanner.clean(l.description), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                            MoneyText(l.amount, currency, color = if (l.amount < 0) extra.expense else extra.income, sign = if (l.amount > 0) Sign.PLUS else Sign.NONE)
                        }
                    }
                }
            }
        }

        // What the app has and the bank doesn't; the last days' ones apart, because the bank is often just late.
        listOf(
            Triple(check.onlyInApp, R.string.check_only_app_title, R.string.check_only_app_hint),
            Triple(check.recent, R.string.check_recent_title, R.string.check_recent_hint),
        ).forEach { (list, title, hint) ->
            if (list.isEmpty()) return@forEach
            item {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                    Text(stringResource(title, list.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(list, key = { it.id }) { t -> DatedEntry(t, data) { onOpenTx(t.id) } }
        }
        if (check.allGood) item {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.SearchOff, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.check_all_good_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private val orange = Color(0xFFFF8C00)

/** One piece of the difference: what it is and how much. */
@Composable
private fun PartLine(part: StatementCheck.Part, check: StatementCheck, cents: Long, currency: String) {
    val extra = LocalExtraColors.current
    val label = when (part) {
        StatementCheck.Part.MISSING -> stringResource(R.string.check_missing_title, check.missing.size)
        StatementCheck.Part.WAITING -> stringResource(R.string.check_waiting_title, check.waiting.size)
        StatementCheck.Part.DIFFERENT -> stringResource(R.string.check_different_title, check.different.size)
        StatementCheck.Part.LIKELY -> stringResource(R.string.check_likely_title)
        StatementCheck.Part.ONLY_IN_APP -> stringResource(R.string.check_only_app_title, check.onlyInApp.size)
        StatementCheck.Part.RECENT -> stringResource(R.string.check_recent_title, check.recent.size)
        StatementCheck.Part.REST -> stringResource(R.string.check_rest_title)
        StatementCheck.Part.UNREAD -> stringResource(R.string.check_unread)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(8.dp))
        MoneyText(cents, currency, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = if (cents < 0) extra.expense else extra.income, sign = if (cents > 0) Sign.PLUS else Sign.NONE)
    }
}

/** An entry with its day (and its description, when the row itself shows something else), so it can be found again. */
@Composable
private fun DatedEntry(t: Txn, data: AppData, onClick: () -> Unit) {
    Column {
        Text(
            listOf(Dates.short(t.date), t.note).filter { it.isNotBlank() }.joinToString(" · "), Modifier.padding(horizontal = 4.dp).padding(top = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        TxRow(t, data, onClick = onClick, verticalPadding = 8.dp)
    }
}

/** "Bank −19.60 · App −18.90" and what lies between them. */
@Composable
private fun BankAndApp(x: StatementCheck.Different, currency: String) {
    val privacy = app.wallettracker.ui.theme.LocalPrivacy.current
    fun money(c: Long) = app.wallettracker.ui.formatMoney(c, currency, privacy, if (c > 0) Sign.PLUS else Sign.NONE)
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.check_bank_and_app, money(x.bank), money(x.app)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(money(x.difference), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = orange)
    }
}

@Composable
private fun BalanceLine(label: String, cents: Long?, currency: String, color: Color = Color.Unspecified, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (bold) FontWeight.SemiBold else null)
        if (cents == null) Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else MoneyText(cents, currency, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, sign = if (bold && cents > 0) Sign.PLUS else Sign.NONE)
    }
}
