@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.wallettracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.items
import app.wallettracker.ui.label
import app.wallettracker.ui.allNames
import app.wallettracker.ui.theme.WShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.BorderStroke
import app.wallettracker.ui.CategoryFields
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import app.wallettracker.ui.theme.LocalExtraColors
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.SuggestionChip
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.wallettracker.domain.Suggest
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wallettracker.R
import app.wallettracker.data.Account
import app.wallettracker.data.Category
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.SplitPart
import app.wallettracker.data.CatPart
import app.wallettracker.ui.PlaceValue
import app.wallettracker.ui.ChoiceTiles
import app.wallettracker.ui.MoreOptionsButton
import app.wallettracker.ui.OptionRow
import app.wallettracker.ui.OptionSwitchRow
import androidx.compose.foundation.layout.PaddingValues
import app.wallettracker.ui.TileText
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Tune
import app.wallettracker.ui.CompactCategoryField
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.InputChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateListOf
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.domain.Money
import app.wallettracker.ui.AppViewModel
import app.wallettracker.ui.CategoryIcons
import app.wallettracker.ui.ColorDot
import app.wallettracker.ui.Dates
import app.wallettracker.ui.IconBadge
import app.wallettracker.ui.displayName
import app.wallettracker.ui.formatMoney
import app.wallettracker.ui.kindLabel
import app.wallettracker.ui.rateToInput
import java.time.LocalDate

@Composable
fun EditTransactionScreen(
    vm: AppViewModel, txId: Long, initialKind: TxKind?, onClose: () -> Unit,
    /** Opened from an entry's details to add its fee or refund. */
    linkTo: Long? = null, linkKind: app.wallettracker.data.LinkKind? = null,
    /** Opened from "Crediti e debiti" to log the repayment of this debt. */
    repayDebt: Long? = null,
    /** Opened from a trip's own entries: the new entry belongs to that trip. */
    presetTrip: Long? = null,
) {
    val ctx = LocalContext.current
    val data by vm.data.collectAsState()
    val existing = remember(data.loaded) { data.transactions.find { it.id == txId } }

    var initialized by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(initialKind ?: TxKind.EXPENSE) }
    var amountText by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var subcategoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var accountId by rememberSaveable { mutableStateOf<Long?>(null) }
    var toAccountId by rememberSaveable { mutableStateOf<Long?>(null) }
    var split by rememberSaveable { mutableStateOf(false) }
    val splitTexts = rememberSaveable(saver = app.wallettracker.ui.textsSaver) { mutableStateMapOf<Long, String>() }
    var feeText by rememberSaveable { mutableStateOf("") }
    var receivedText by rememberSaveable { mutableStateOf("") }
    var updateRate by rememberSaveable { mutableStateOf(true) }
    var date by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var note by rememberSaveable { mutableStateOf("") }
    var place by rememberSaveable { mutableStateOf("") } // the store
    /** The country was picked for this entry (not just the last one used): an online purchase keeps it. */
    var countryChosen by rememberSaveable { mutableStateOf(false) }
    var city by rememberSaveable { mutableStateOf("") }
    var country by rememberSaveable { mutableStateOf("") }
    var online by rememberSaveable { mutableStateOf(false) }
    // Bought online: the online shop or website, or "Same as store" (copies the store, locked). 11 Dec 2026.
    var shop by rememberSaveable { mutableStateOf("") }
    var shopSame by rememberSaveable { mutableStateOf(false) }
    val sameDefault by vm.onlineSameAsStore.collectAsState()
    /** Switches "Bought online"; switched on, "Same as store" starts as chosen in Settings (off unless changed). */
    fun setOnline(on: Boolean) {
        if (on && !online) shopSame = sameDefault
        online = on
    }
    var tripId by rememberSaveable { mutableStateOf<Long?>(null) }
    /** The trip was chosen by hand (or kept from the saved entry): the date no longer changes it. */
    var tripTouched by rememberSaveable { mutableStateOf(false) }
    // A bill divided into categories: the first category is the one chosen above, it gets what's left.
    var catSplit by rememberSaveable { mutableStateOf(false) }
    val partRows = rememberSaveable(saver = partsSaver) { mutableStateListOf<PartRow>() }
    var linkedTo by rememberSaveable { mutableStateOf<Long?>(null) }
    var link by rememberSaveable { mutableStateOf<app.wallettracker.data.LinkKind?>(null) }
    var viaId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickLink by remember { mutableStateOf(false) }
    var debtId by rememberSaveable { mutableStateOf<Long?>(null) }
    // A new payment can carry its fee and/or its refund, filled in right here (saved together, linked to it).
    var hasFee by rememberSaveable { mutableStateOf(false) }
    var hasRefund by rememberSaveable { mutableStateOf(false) }
    /** The fee typed by hand (when [extraTyped]). */
    var extraText by rememberSaveable { mutableStateOf("") }
    var refundText by rememberSaveable { mutableStateOf("") }
    /** False = the fee follows the amount as [extraPct] (tenths of a percent); true = typed by hand. */
    var extraTyped by rememberSaveable { mutableStateOf(false) }
    var extraPct by rememberSaveable { mutableStateOf(10) }
    var refundAccountId by rememberSaveable { mutableStateOf<Long?>(null) }
    var refundDate by rememberSaveable { mutableStateOf<Long?>(null) } // null = same day as the payment
    var refundNote by rememberSaveable { mutableStateOf("") }
    /** The fee is the card's own (not typed for this payment): it goes when another account is chosen. */
    var feeOfCard by rememberSaveable { mutableStateOf(false) }
    // A card with a foreign-payment fee (Settings → Accounts) starts with the fee chosen while travelling:
    // remembered per card, as before (choose "Nessuna" when back home).
    LaunchedEffect(accountId, initialized) {
        val acc = accountId?.let { data.accountById[it] } ?: return@LaunchedEffect
        if (!initialized || existing != null || link != null) return@LaunchedEffect
        val abroad = acc.foreignFeePct > 0 && vm.abroad(acc.id)
        if (abroad && (!hasFee || feeOfCard)) {
            hasFee = true
            feeOfCard = true
            extraTyped = false
            extraPct = kotlin.math.round(acc.foreignFeePct * 10).toInt()
        } else if (!abroad && feeOfCard) {
            hasFee = false
            feeOfCard = false
        }
    }
    var pickDebt by remember { mutableStateOf(false) }

    /** The amount filled in from a credit or debt; as long as it isn't changed by hand it follows the account's currency. */
    var debtFilled by rememberSaveable { mutableStateOf("") }
    /** The link to the shared purchase came with the debt: it goes with it. */
    var linkOfDebt by rememberSaveable { mutableStateOf(false) }

    /** What's left of a debt, in the currency of the account chosen; blank (to type) when there's no rate. */
    fun debtAmount(d: app.wallettracker.data.Debt): String {
        val cur = accountId?.let { data.accountById[it]?.currency } ?: d.currency
        return data.fx.convertOrNull(data.debtRemaining(d), d.currency, cur)?.let { Money.toInput(it) } ?: ""
    }
    LaunchedEffect(accountId) {
        val d = data.debts.firstOrNull { it.id == debtId } ?: return@LaunchedEffect
        if (debtFilled.isNotEmpty() && amountText == debtFilled) { amountText = debtAmount(d); debtFilled = amountText }
    }

    /**
     * This entry repays [id]: the right kind, what's left as the amount, and (for money coming back) the Refunds category.
     * [opened]: the page was opened for it, so everything is filled in; chosen in the options, what's already typed stays.
     */
    fun applyDebt(id: Long, opened: Boolean) {
        val d = data.debts.firstOrNull { it.id == id } ?: return
        val before = data.debts.firstOrNull { it.id == debtId }?.let { data.personById[it.personId]?.name }
        debtId = id
        val owesMe = d.direction == app.wallettracker.data.DebtDirection.OWED_TO_ME
        kind = if (owesMe) TxKind.INCOME else TxKind.EXPENSE
        split = false
        // An account in the debt's own currency, when there is one: nothing to convert.
        if (opened && accountId?.let { data.accountById[it]?.currency } != d.currency) data.moneyAccounts.firstOrNull { it.currency == d.currency }?.let { accountId = it.id }
        if (opened || amountText.isBlank() || amountText == debtFilled) { amountText = debtAmount(d); debtFilled = amountText }
        if (linkOfDebt) { linkedTo = null; link = null; linkOfDebt = false } // the purchase of the debt chosen before
        if (owesMe) {
            if (opened || categoryId?.let { data.categoryById[it]?.kind } != CategoryKind.INCOME) {
                categoryId = data.categories.firstOrNull { it.key == "refunds" && !it.archived }?.id
                subcategoryId = null
            }
            // Money back for a shared purchase also shows under that purchase.
            if (linkedTo == null) d.originTxnId?.takeIf { data.txnById.containsKey(it) }?.let { linkedTo = it; link = app.wallettracker.data.LinkKind.REFUND; linkOfDebt = true }
        }
        if (note.isBlank() || note == before) note = data.personById[d.personId]?.name.orEmpty()
    }

    /** Links this entry to [parentId] as its fee or refund, and fills in the sensible defaults. */
    fun applyLink(parentId: Long, k: app.wallettracker.data.LinkKind) {
        val p = data.txnById[parentId] ?: return
        linkedTo = parentId
        link = k
        accountId = p.accountId ?: p.splits.maxByOrNull { it.amount }?.accountId ?: accountId
        split = false
        subcategoryId = null
        hasFee = false
        hasRefund = false
        if (k == app.wallettracker.data.LinkKind.FEE) {
            // Locked to the purchase: category "Commissioni", same account, day and platform.
            kind = TxKind.EXPENSE
            categoryId = null
            date = p.date
            viaId = p.viaId
            place = ""
            catSplit = false
            debtId = null
            // The usual case (a card payment abroad): 1% of it, ready; one tap changes it.
            if (amountText.isBlank()) amountText = Money.toInput((p.amount * 10 + 500) / 1000)
        } else {
            kind = TxKind.INCOME
            categoryId = data.categories.firstOrNull { it.key == "refunds" && !it.archived }?.id
        }
    }
    var showErrors by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    // "Opzioni aggiuntive": the menu with what's used less often.
    var showOptions by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var pickTrip by remember { mutableStateOf(false) }
    var newTrip by remember { mutableStateOf(false) }
    // "Inviato a / Ricevuto da": who the money went to / came from (14 Dec 2026).
    var personId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickPerson by remember { mutableStateOf(false) }
    var newPerson by remember { mutableStateOf(false) }
    var editFee by remember { mutableStateOf(false) }
    var editRefund by remember { mutableStateOf(false) }

    /**
     * What the user has written here, to ask before it's thrown away. Not what the page fills in by itself (the trip of
     * the day, the last account, a card's own fee); in a new entry a tap on an account or a day alone isn't worth a question.
     */
    fun written(): String {
        fun money(s: String): Any = Money.parse(s) ?: s
        val typed = listOf(
            money(amountText), note.trim(), place.trim(), city.trim(), online, shop.trim(), categoryId, subcategoryId, personId,
            split, splitTexts.filterValues { it.isNotBlank() }.toSortedMap().mapValues { money(it.value) }, money(feeText), money(receivedText),
            catSplit, partRows.map { listOf(it.categoryId, it.subcategoryId, money(it.text)) }, hasFee && !feeOfCard, extraTyped, money(extraText),
            hasRefund, money(refundText), refundNote.trim(), linkedTo, link, debtId,
        )
        val chosen = if (existing != null) listOf(kind, accountId, toAccountId, date, tripId, country, shopSame) else emptyList()
        return (typed + chosen).toString()
    }
    /** [written] when the page was opened. */
    var atStart by rememberSaveable { mutableStateOf<String?>(null) }
    var askLeave by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(data.loaded) {
        if (initialized || !data.loaded) return@LaunchedEffect
        val t = existing
        if (t != null) {
            kind = t.kind
            amountText = Money.toInput(t.amount)
            categoryId = t.categoryId
            subcategoryId = t.subcategoryId
            accountId = t.accountId
            toAccountId = t.toAccountId
            split = t.isSplit
            t.splits.forEach { splitTexts[it.accountId] = Money.toInput(it.amount) }
            feeText = Money.toInput(t.fee)
            receivedText = t.amountIn?.let { Money.toInput(it) } ?: ""
            date = t.date
            note = t.note
            place = t.place
            city = t.city
            // An online purchase saved without a country stays "Ovunque" (not the last country used).
            // A city saved with "no country" keeps none.
            country = if ((t.online || t.city.isNotBlank()) && t.country.isBlank()) "" else t.country.ifBlank { vm.lastCountry() }
            countryChosen = t.country.isNotBlank()
            online = t.online
            shop = t.shop
            personId = t.personId
            shopSame = t.online && t.shop.isNotBlank() && t.shop.trim().equals(t.place.trim(), ignoreCase = true)
            tripId = t.tripId
            tripTouched = true
            if (t.hasParts) {
                catSplit = true
                categoryId = t.parts[0].categoryId
                subcategoryId = t.parts[0].subcategoryId
                partRows.clear()
                partRows.addAll(t.parts.drop(1).map { PartRow(it.categoryId, it.subcategoryId, Money.toInput(it.amount)) })
            }
            linkedTo = t.linkedTo
            link = t.link
            viaId = t.viaId
            debtId = t.debtId
            // Correcting an old transfer must not bring back its old exchange rate.
            updateRate = false
        } else {
            // New entry: start from the account used most recently.
            accountId = data.transactions.firstOrNull { it.accountId != null && it.accountId !in data.cryptoIds }?.accountId
                ?.takeIf { id -> data.moneyAccounts.any { it.id == id } }
                ?: data.moneyAccounts.firstOrNull()?.id
            country = vm.lastCountry()
            // During a trip, a new entry belongs to it (one tap removes it).
            if (presetTrip != null && data.tripById.containsKey(presetTrip)) { tripId = presetTrip; tripTouched = true }
            else tripId = data.tripOn(date)?.id
        }
        if (existing == null && linkTo != null && linkKind != null) applyLink(linkTo, linkKind)
        if (existing == null && repayDebt != null) applyDebt(repayDebt, opened = true)
        initialized = true
        atStart = written()
    }
    // A new entry's trip follows its date (until chosen by hand).
    LaunchedEffect(date, initialized) {
        if (initialized && existing == null && !tripTouched) tripId = data.tripOn(date)?.id
    }

    // Accounts offered: active ones, plus any archived account this entry already uses.
    val accounts = remember(data, existing) {
        val used = setOfNotNull(existing?.accountId, existing?.toAccountId) + (existing?.splits?.map { it.accountId } ?: emptyList())
        data.accounts.filter { !it.archived || it.id in used }
    }
    val moneyTiles = remember(accounts) { accounts.filter { !it.isCrypto } }
    val categoryKind = if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
    val categories = remember(data, kind, existing) {
        data.categories.filter { it.kind == categoryKind && (!it.archived || it.id == existing?.categoryId || existing?.parts.orEmpty().any { p -> p.categoryId == it.id }) }
    }
    val fromCrypto = kind == TxKind.TRANSFER && accountId in data.cryptoIds
    val withCrypto = fromCrypto || (kind == TxKind.TRANSFER && toAccountId in data.cryptoIds)
    val currency = (if (fromCrypto) toAccountId else accountId ?: splitTexts.keys.firstOrNull())?.let { data.accountById[it]?.currency } ?: data.mainCurrency
    // One payment, one currency: € 50 and R$ 50 can't be the two halves of 100.
    val splitAccounts = remember(moneyTiles, currency) { moneyTiles.filter { it.currency == currency || it.id in splitTexts } }
    val toCurrency = toAccountId?.let { data.accountById[it]?.currency }
    val crossCurrency = kind == TxKind.TRANSFER && !withCrypto && toCurrency != null && toCurrency != currency

    // ----- validation -----
    // Splitting only makes sense for a payment (expense), not for money coming in.
    val splitting = split && kind == TxKind.EXPENSE
    val amount = Money.parse(amountText)
    val parts = if (splitting) {
        splitTexts.mapNotNull { (acc, txt) -> Money.parse(txt)?.takeIf { it > 0 }?.let { SplitPart(acc, it) } }
    } else emptyList()
    val partsSum = parts.sumOf { it.amount }
    // The sub-category is required when the chosen category has any (the user's choice).
    val subsHere = data.subsOf(categoryId)
    // A fee of a purchase: everything but the amount and the note comes from the purchase (locked).
    val feeParent = if (link == app.wallettracker.data.LinkKind.FEE) linkedTo?.let { data.txnById[it] }?.takeIf { it.id != existing?.id } else null
    val isFeeForm = feeParent != null
    // "Inviato a / Ricevuto da": only where the category or sub-category asks for it (the user's wish, 14 Dec 2026).
    val asksPerson = kind != TxKind.TRANSFER && !isFeeForm && (
        categoryId?.let { data.categoryById[it] }?.askPerson == true ||
            subcategoryId?.let { data.subcategoryById[it] }?.takeIf { it.categoryId == categoryId }?.askPerson == true
        )
    // The fee/refund filled in on this screen: only for a new payment that isn't itself linked.
    val showExtras = existing == null && kind == TxKind.EXPENSE && link == null
    val autoFee = ((amount ?: 0L) * extraPct + 500) / 1000
    val extraCents: Long? = if (!hasFee) null else if (!extraTyped) autoFee else Money.parse(extraText)
    val refundCents: Long? = if (hasRefund) Money.parse(refundText) else null
    // A bill divided into categories: the rows below, and what's left for the first category.
    val catSplitting = catSplit && kind == TxKind.EXPENSE && !isFeeForm
    val rowAmounts = if (catSplitting) partRows.map { Money.parse(it.text) ?: 0L } else emptyList()
    val firstShare = (amount ?: 0L) - rowAmounts.sum()
    val problem: Int? = when {
        amount == null || amount <= 0 -> R.string.err_amount
        // A percentage of a tiny payment can be less than a cent: then there is no fee.
        showExtras && ((hasFee && extraTyped && (extraCents ?: 0L) <= 0L) || (hasRefund && (refundCents ?: 0L) <= 0L)) -> R.string.err_extra_amount
        kind != TxKind.TRANSFER && categoryId == null && link != app.wallettracker.data.LinkKind.FEE -> R.string.err_category
        kind != TxKind.TRANSFER && subsHere.isNotEmpty() && subsHere.none { it.id == subcategoryId } -> R.string.subcategory_required
        kind != TxKind.TRANSFER && !splitting && (accountId == null || accountId in data.cryptoIds) -> R.string.err_account
        splitting && parts.size == 1 && partsSum == amount -> R.string.split_one_account
        splitting && parts.size < 2 -> R.string.err_split_two
        splitting && partsSum != amount -> R.string.err_split_sum
        kind == TxKind.TRANSFER && (accountId == null || toAccountId == null) -> R.string.err_transfer_accounts
        kind == TxKind.TRANSFER && accountId == toAccountId -> R.string.err_transfer_same
        kind == TxKind.TRANSFER && accountId in data.cryptoIds && toAccountId in data.cryptoIds -> R.string.err_transfer_crypto_both
        crossCurrency && (Money.parse(receivedText) ?: 0L) <= 0L -> R.string.err_received
        catSplitting && partRows.isEmpty() -> R.string.err_parts_none
        catSplitting && partRows.any { it.categoryId == null } -> R.string.err_category
        catSplitting && partRows.any { r -> data.subsOf(r.categoryId).let { s -> s.isNotEmpty() && s.none { it.id == r.subcategoryId } } } -> R.string.subcategory_required
        catSplitting && rowAmounts.any { it <= 0L } -> R.string.err_parts_amount
        catSplitting && firstShare <= 0L -> R.string.err_parts_sum
        else -> null
    }

    var saved by remember { mutableStateOf(false) }
    fun save() {
        if (problem != null || amount == null) {
            showErrors = true
            return
        }
        if (saved) return // tapped twice: one entry
        saved = true
        val isTransfer = kind == TxKind.TRANSFER
        // A transfer between currencies tells us the real rate: optionally keep it for the totals.
        val received = Money.parse(receivedText)
        if (crossCurrency && updateRate && received != null && received > 0 && toCurrency != null) {
            val implied = received.toDouble() / amount // units of toCurrency per unit of currency
            val main = data.mainCurrency
            when {
                currency == main -> vm.setRate(toCurrency, implied)
                toCurrency == main -> vm.setRate(currency, 1.0 / implied)
                else -> data.fx.perMain(currency)?.takeIf { it > 0.0 }?.let { vm.setRate(toCurrency, it * implied) }
            }
        }
        // Expense and income swapped after linking: a refund is money coming in, a fee is money going out.
        val linkFits = existing?.kind == kind || (link == app.wallettracker.data.LinkKind.REFUND) == (kind == TxKind.INCOME)
        val base =
            Txn(
                id = existing?.id ?: 0,
                kind = kind,
                date = date,
                amount = amount,
                categoryId = if (isTransfer) null else categoryId,
                subcategoryId = if (isTransfer) null else subcategoryId?.takeIf { s -> subsHere.any { it.id == s } },
                accountId = if (splitting) null else accountId,
                toAccountId = if (isTransfer) toAccountId else null,
                amountIn = if (crossCurrency) Money.parse(receivedText) else null,
                fee = if (isTransfer && !fromCrypto) Money.parse(feeText) ?: 0L else 0L,
                note = note.trim(),
                createdAt = existing?.createdAt ?: 0L,
                splits = parts,
                // Kept as they were: the bank line it came from (so it's never imported twice) and its recurring entry.
                importRef = existing?.importRef,
                recurringId = existing?.recurringId,
                place = if (isTransfer) "" else place.trim(),
                linkedTo = if (isTransfer || !linkFits) null else linkedTo,
                link = if (isTransfer || linkedTo == null || !linkFits) null else link,
                viaId = null, // "Pagato tramite" was merged into the online shop (DB 13)
                debtId = if (isTransfer) null else debtId?.takeIf { id ->
                    val d = data.debts.firstOrNull { it.id == id }
                    d != null && (existing?.kind == kind || (d.direction == app.wallettracker.data.DebtDirection.OWED_TO_ME) == (kind == TxKind.INCOME))
                },
                // The city stays even when bought online (a cinema ticket on its site). An online purchase with no city has a
                // country only when one was picked for it (a shop that sells in one country only); otherwise it's "anywhere" (a subscription).
                city = if (isTransfer) "" else city.trim(),
                country = when {
                    isTransfer -> ""
                    city.isNotBlank() -> country
                    online && countryChosen -> country
                    else -> ""
                },
                online = !isTransfer && online,
                shop = if (isTransfer || !online) "" else if (shopSame && place.isNotBlank()) place.trim() else shop.trim(),
                personId = (if (asksPerson) personId
                    // The category doesn't ask for it any more: the person saved with this entry stays.
                    else existing?.personId?.takeIf { !isTransfer && kind == existing.kind && categoryId == existing.categoryId && subcategoryId == existing.subcategoryId })
                    ?.takeIf { id -> data.personById.containsKey(id) },
                tripId = tripId?.takeIf { id -> data.tripById.containsKey(id) },
                parts = if (catSplitting && categoryId != null) {
                    val sub = subcategoryId?.takeIf { s -> subsHere.any { it.id == s } }
                    (listOf(CatPart(categoryId!!, sub, firstShare)) + partRows.mapIndexed { i, r -> CatPart(r.categoryId!!, r.subcategoryId, rowAmounts[i]) })
                        .groupBy { it.categoryId to it.subcategoryId }.map { (k, l) -> CatPart(k.first, k.second, l.sumOf { it.amount }) }
                        .takeIf { it.size > 1 } ?: emptyList()
                } else emptyList(),
            )
        // A fee takes everything from its purchase: category "Commissioni", account, day, platform, place, trip.
        val toSave = if (feeParent != null) base.copy(
            kind = TxKind.EXPENSE, categoryId = null, subcategoryId = null, splits = emptyList(), place = "", debtId = null,
            accountId = feeParent.accountId ?: feeParent.splits.maxByOrNull { it.amount }?.accountId ?: accountId,
            date = feeParent.date, viaId = feeParent.viaId, city = feeParent.city, country = feeParent.country,
            online = feeParent.online, shop = feeParent.shop, tripId = feeParent.tripId, parts = emptyList(),
        ) else base
        if (toSave.country.isNotBlank()) vm.setLastCountry(toSave.country)
        // The fee and the refund filled in on this screen are saved together with the payment, linked to it.
        val feeCents = if (showExtras) extraCents ?: 0L else 0L
        val backCents = if (showExtras) refundCents ?: 0L else 0L
        val children = listOfNotNull(
            if (feeCents > 0L) app.wallettracker.data.WalletDb.feeFor(toSave, feeCents) else null,
            if (backCents <= 0L) null else Txn(
                kind = TxKind.INCOME, date = refundDate ?: toSave.date, amount = backCents,
                categoryId = data.categories.firstOrNull { it.key == "refunds" && !it.archived }?.id,
                accountId = refundAccountId?.takeIf { id -> accounts.any { it.id == id && it.currency == currency } } ?: toSave.accountId ?: toSave.splits.maxByOrNull { it.amount }?.accountId,
                note = refundNote.trim(), link = app.wallettracker.data.LinkKind.REFUND, tripId = toSave.tripId,
            ),
        )
        if (children.isNotEmpty()) vm.saveTxnWithLinked(toSave, children) else vm.saveTxn(toSave)
        if (withCrypto) vm.offerCoinsFor.value = listOfNotNull(toSave.accountId, toSave.toAccountId).firstOrNull { it in data.cryptoIds }
        onClose()
    }

    // Closed by mistake (the X or the phone's Back) with something written: ask first. With the number pad open, Back closes the pad.
    val unsaved = !saved && atStart != null && atStart != written()
    androidx.activity.compose.BackHandler(enabled = unsaved) { askLeave = true }

    /** The new payment's own fee, on or off ("Commissione pagata"). A card with a foreign-payment fee remembers it for its next payments. */
    fun setFee(on: Boolean) {
        hasFee = on
        feeOfCard = false
        val acc = accountId?.let { data.accountById[it] }
        if (acc != null && acc.foreignFeePct > 0) vm.setAbroad(acc.id, on)
        if (on) {
            extraTyped = false
            extraPct = acc?.foreignFeePct?.takeIf { it > 0 }?.let { kotlin.math.round(it * 10).toInt() } ?: 10
        }
    }

    // "Opzioni aggiuntive": what's used less often, in a menu that opens from the bottom. Its button says what's in
    // use in it (a trip set by itself, a card's foreign fee…), so nothing set is ever hidden.
    val optionsAvailable = !isFeeForm && (data.trips.isNotEmpty() || kind != TxKind.TRANSFER)
    val inUse = buildList {
        tripId?.let { data.tripById[it] }?.let { add(it.name) }
        if (kind != TxKind.TRANSFER) {
            // Bought online, and where (the online shop, or the store when "Same as store").
            if (online) add(stringResource(R.string.place_bought_online) + ((if (shopSame && place.isNotBlank()) place else shop).trim().takeIf { it.isNotEmpty() }?.let { ": $it" } ?: ""))
            if (showExtras && hasFee) add(stringResource(R.string.extra_seg_fee))
            if (showExtras && hasRefund) add(stringResource(R.string.extra_seg_refund))
            if (catSplitting) add(stringResource(R.string.parts_toggle))
            if (splitting) add(stringResource(R.string.split_toggle))
            if (linkedTo != null && link != null && linkedTo != existing?.id) add(stringResource(R.string.linked_short))
            if (debtId != null) add(stringResource(R.string.debt_short))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { if (unsaved) askLeave = true else onClose() }) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close)) }
                },
                title = { Text(stringResource(if (existing != null) R.string.edit_entry else R.string.new_entry)) },
                actions = {
                    if (existing != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // The type of entry: three tiles, the same as every other choice on this page.
            if (!isFeeForm) ChoiceTiles(
                TxKind.entries, 3, isSelected = { it == kind },
                onClick = { k ->
                    kind = k
                    val c = categoryId?.let { data.categoryById[it] }
                    if (c != null && c.kind != (if (k == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE)) {
                        categoryId = null
                        subcategoryId = null
                    }
                    if (k != TxKind.EXPENSE) split = false
                },
            ) { k -> TileText(stringResource(when (k) { TxKind.EXPENSE -> R.string.kind_expense; TxKind.INCOME -> R.string.kind_income; TxKind.TRANSFER -> R.string.kind_transfer_short })) }

            AmountInput(amountText, Money.symbol(currency), autoFocus = existing == null) { amountText = it }

            // A fee of a purchase: category, account, platform and day are the purchase's (shown, not editable).
            if (feeParent != null) {
                FeeLockedCard(data, feeParent)
                // Linked by mistake (or not this entry's purchase): without this it could only be deleted.
                if (linkTo == null) TextButton(onClick = { linkedTo = null; link = null }) { Text(stringResource(R.string.link_remove)) }
            }

            // The category in one field ("Cibo › Bar"), and right under it the description (the user's choice, 6 Dec 2026).
            if (!isFeeForm && kind != TxKind.TRANSFER) {
                CompactCategoryField(
                    categories, data.subcategories, categoryId, subcategoryId,
                    isError = showErrors && link != app.wallettracker.data.LinkKind.FEE, data = data,
                    // New ones can be made right here, without losing what's already typed.
                    onCreateCategory = { name, icon, names -> vm.quickAddCategory(name, categoryKind, names, icon) },
                    onCreateSubcategory = { catId, name, emoji, color, names, ask -> vm.quickAddSubcategory(catId, name, emoji, color, names, ask) },
                ) { c, s ->
                    categoryId = c
                    subcategoryId = s
                }
            }
            // Who the money went to / came from: slides open under the category when it asks for it.
            AnimatedVisibility(
                visible = asksPerson,
                enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(280), expandFrom = Alignment.Top) +
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(280, delayMillis = 60)),
                exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(220), shrinkTowards = Alignment.Top) +
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
            ) {
                app.wallettracker.ui.PickerField(
                    label = stringResource(if (kind == TxKind.INCOME) R.string.person_received_from else R.string.person_sent_to),
                    value = personId?.let { data.personById[it] }?.name,
                    placeholder = stringResource(R.string.person_choose),
                    leading = null, isError = false, icon = Icons.Rounded.Person,
                ) { pickPerson = true }
            }
            val noteField: @Composable () -> Unit = {
                NoteField(data, note, { note = it }, suggestions = if (isFeeForm) emptyList() else remember(data, kind, note, categoryId, subcategoryId) {
                    Suggest.forNote(data, kind, note).filter { !(it.categoryId == categoryId && it.subcategoryId == subcategoryId) }
                }) { hit ->
                    note = hit.note
                    categoryId = hit.categoryId
                    subcategoryId = hit.subcategoryId
                    if (!splitting) hit.accountId?.takeIf { id -> accounts.any { it.id == id } }?.let { accountId = it }
                }
            }
            if (kind != TxKind.TRANSFER) noteField()

            if (!isFeeForm) {
                if (kind == TxKind.TRANSFER) {
                    FieldLabel(stringResource(R.string.transfer_from_title))
                    AccountTiles(accounts, accountId) { accountId = it }
                    FieldLabel(stringResource(R.string.transfer_to_title))
                    AccountTiles(accounts, toAccountId) { toAccountId = it }
                    if (!fromCrypto) MoneyField(feeText, stringResource(R.string.fee), Money.symbol(currency)) { feeText = it }
                    if (withCrypto) {
                        Text(
                            stringResource(R.string.crypto_transfer_hint),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (crossCurrency) {
                        MoneyField(receivedText, stringResource(R.string.received_amount), Money.symbol(toCurrency)) { receivedText = it }
                        val received = Money.parse(receivedText)
                        if (amount != null && amount > 0 && received != null && received > 0) {
                            val implied = received.toDouble() / amount
                            Text(
                                stringResource(R.string.implied_rate, "1 ${Money.symbol(currency)} = ${rateToInput(implied)} ${Money.symbol(toCurrency)}"),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            app.wallettracker.ui.SwitchRow(stringResource(R.string.use_rate_for_totals), Icons.Rounded.Calculate, updateRate) { updateRate = it }
                        }
                    }
                } else {
                    FieldLabel(stringResource(if (kind == TxKind.INCOME) R.string.income_to_title else R.string.paid_with))
                    // Split between accounts (switched on in "Opzioni aggiuntive"): one amount per account, here.
                    if (splitting) SplitEditor(splitAccounts, splitTexts, amount ?: 0L, currency)
                    else AccountTiles(moneyTiles, accountId) { accountId = it }
                }

                FieldLabel(stringResource(R.string.date))
                DateTiles(date, onPick = { date = it }, onCalendar = { pickDate = true })

                if (kind != TxKind.TRANSFER) {
                    // The city with the country's box next to it, then the store (the user's design).
                    FieldLabel(stringResource(R.string.place_where))
                    app.wallettracker.ui.CityCountryRow(
                        data, PlaceValue(city, country, online),
                        onPlace = {
                            val turnedOnline = it.online && !online
                            city = it.city; country = it.country; setOnline(it.online)
                            if (turnedOnline && !countryChosen && city.isBlank()) country = ""
                        },
                        onCountryChosen = { countryChosen = true; vm.setLastCountry(it) },
                    )
                    app.wallettracker.ui.StoreField(data, place, categoryId, subcategoryId, onChange = { place = it }) { picked ->
                        // A store used before brings its city, country and "online", unless a city is already there.
                        if (city.isBlank()) app.wallettracker.ui.storeHome(data, picked)?.let { home ->
                            city = home.city
                            // Bought online with no city: that store's own country, or none ("anywhere"), never the default one.
                            country = if (home.online && home.city.isBlank()) home.country else home.country.ifBlank { country }
                            setOnline(home.online || online)
                            if (home.country.isNotBlank()) { countryChosen = true; vm.setLastCountry(home.country) }
                        }
                    }

                }
            }
            if (kind == TxKind.TRANSFER) noteField()

            if (optionsAvailable) MoreOptionsButton(stringResource(R.string.more_options), inUse.joinToString(" · ").ifEmpty { null }, inUse.size) { showOptions = true }

            if (showErrors && problem != null) {
                Text(stringResource(problem), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Button(onClick = ::save, modifier = Modifier.fillMaxWidth().height(56.dp), shape = WShape.button) {
                Text(stringResource(R.string.save), style = MaterialTheme.typography.titleMedium)
            }
        }
    }

    if (pickDebt) {
        DebtPickerSheet(data, kind, onDismiss = { pickDebt = false }, onNone = if (debtId != null) ({
            if (amountText == debtFilled) amountText = ""
            if (linkOfDebt) { linkedTo = null; link = null; linkOfDebt = false }
            if (note == data.debts.firstOrNull { it.id == debtId }?.let { data.personById[it.personId]?.name }) note = ""
            debtId = null; debtFilled = ""; pickDebt = false
        }) else null) { id -> pickDebt = false; applyDebt(id, opened = false) }
    }

    if (pickLink) {
        val linked = linkedTo?.let { data.txnById[it] }?.takeIf { it.id != existing?.id } != null && link != null
        LinkPickerSheet(
            data, exclude = existing?.id, current = if (linked) link else null, income = kind == TxKind.INCOME,
            onDismiss = { pickLink = false }, onUnlink = { linkedTo = null; link = null; pickLink = false },
        ) { parentId, k ->
            pickLink = false
            applyLink(parentId, k)
        }
    }

    // "Opzioni aggiuntive": one short list, every option the same slim row (name, what's chosen, an arrow or a
    // switch); each opens its own small list. The user's wish, 6 Dec 2026, after big tiles and groups made it a mess.
    if (showOptions) OptionsSheet(onDismiss = { showOptions = false }) {
        val isTransfer = kind == TxKind.TRANSFER
        val none = stringResource(R.string.extra_none)
        val privacy = app.wallettracker.ui.theme.LocalPrivacy.current
        val trip = tripId?.let { data.tripById[it] }
        OptionRow(Icons.Rounded.Luggage, stringResource(R.string.trip_row), trip?.name ?: none, onClick = { pickTrip = true }, valueStrong = trip != null)
        if (!isTransfer) {
            if (showExtras) {
                val fee = extraCents?.takeIf { it > 0 }
                OptionRow(
                    Icons.Rounded.Percent, stringResource(R.string.fee_row),
                    fee?.let { formatMoney(it, currency, privacy) + (if (!extraTyped) " · ${app.wallettracker.ui.percentText(extraPct / 10.0)}%" else "") } ?: stringResource(R.string.none_f),
                    onClick = { editFee = true }, valueStrong = fee != null,
                )
                val refund = refundCents?.takeIf { it > 0 }
                OptionRow(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.refund_row), refund?.let { formatMoney(it, currency, privacy) } ?: none, onClick = { editRefund = true }, valueStrong = refund != null)
            }
            OptionSwitchRow(Icons.Rounded.Language, stringResource(R.string.place_bought_online), online) { on ->
                setOnline(on)
                // Online: no country unless one was picked for it ("Ovunque"); back in a shop: the usual country again.
                if (on && !countryChosen && city.isBlank()) country = ""
                if (!on && country.isBlank()) country = vm.lastCountry()
            }
            // Ticked: the online shop opens right under it, in this same panel (the user's wish, 11 Dec 2026).
            AnimatedVisibility(
                visible = online,
                enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(280), expandFrom = Alignment.Top) +
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(280, delayMillis = 60)),
                exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(220), shrinkTowards = Alignment.Top) +
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
            ) {
                app.wallettracker.ui.OptionSubPanel {
                    app.wallettracker.ui.OnlineShopField(data, shop, place, shopSame, onChange = { shop = it }) { shopSame = it }
                }
            }
            if (kind == TxKind.EXPENSE) {
                // One bill, several categories (e.g. a club: ticket, drinks and food on the same bill): the parts open under it.
                OptionSwitchRow(Icons.Rounded.PieChart, stringResource(R.string.parts_toggle), catSplit) { on -> catSplit = on; if (on && partRows.isEmpty()) partRows.add(PartRow()) }
                if (catSplitting) Box(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 12.dp)) {
                    PartsEditor(data, categories, partRows, firstShare, amount ?: 0L, currency, categoryId, subcategoryId, showErrors)
                }
                // The amounts per account go where the accounts are, on the page.
                if (splitAccounts.size >= 2 || split) OptionSwitchRow(Icons.AutoMirrored.Rounded.CallSplit, stringResource(R.string.split_toggle), split) { split = it }
            }
            val parent = linkedTo?.let { data.txnById[it] }?.takeIf { it.id != existing?.id && link != null }
            OptionRow(
                Icons.Rounded.Link, stringResource(R.string.link_add_title),
                parent?.let { stringResource(if (link == app.wallettracker.data.LinkKind.FEE) R.string.link_fee_of else R.string.link_refund_of) + " " + txTitle(data, it) } ?: none,
                onClick = { pickLink = true }, valueStrong = parent != null,
            )
            val debt = debtId?.let { id -> data.debts.firstOrNull { it.id == id } }
            if (debt != null || data.openDebts.isNotEmpty()) {
                OptionRow(
                    Icons.Rounded.Handshake, stringResource(R.string.debt_repay_title),
                    debt?.let { d -> data.personById[d.personId]?.name ?: "?" } ?: none,
                    onClick = { pickDebt = true }, valueStrong = debt != null,
                )
                if (debt != null) DebtNote(data, debt, existing?.id, amount ?: 0L, currency)
            }
        }
    }
    if (pickTrip) TripPickerSheet(data, tripId, date, onDismiss = { pickTrip = false }, onNew = { newTrip = true }) { tripId = it; tripTouched = true; pickTrip = false }
    if (newTrip) NewTripDialog(date, onDismiss = { newTrip = false }) { name, from, to ->
        newTrip = false
        pickTrip = false
        scope.launch {
            tripId = vm.saveTrip(app.wallettracker.data.Trip(name = name, startDate = from, endDate = to, currency = currency))
            tripTouched = true
        }
    }
    if (pickPerson) PersonPickerSheet(data.people, personId, income = kind == TxKind.INCOME, onDismiss = { pickPerson = false }, onNew = { newPerson = true }) { personId = it; pickPerson = false }
    if (newPerson) PersonDialog(vm, null, onDismiss = { newPerson = false }) { id -> newPerson = false; pickPerson = false; personId = id }
    if (editFee) {
        val payAcc = accountId?.let { data.accountById[it] }
        val isFee = hasFee
        FeeSheet(
            currentText = if (isFee) (if (!extraTyped) (if (autoFee > 0) Money.toInput(autoFee) else "") else extraText) else null,
            currentPct = if (isFee && !extraTyped) extraPct else null,
            cardPct = payAcc?.foreignFeePct ?: 0.0, purchase = amount ?: 0L, currency = currency,
            onDismiss = { editFee = false },
            onRemove = if (isFee) ({ setFee(false); editFee = false }) else null,
        ) { pct, text ->
            setFee(true)
            if (pct != null) { extraTyped = false; extraPct = pct } else { extraTyped = true; extraText = text }
            feeOfCard = pct != null && (payAcc?.foreignFeePct ?: 0.0) > 0 && pct == kotlin.math.round((payAcc?.foreignFeePct ?: 0.0) * 10).toInt()
            editFee = false
        }
    }
    if (editRefund) {
        val isRefund = hasRefund
        RefundSheet(
            currentText = if (isRefund) refundText else "", account = refundAccountId ?: accountId, day = refundDate ?: date, note = if (isRefund) refundNote else "",
            // In the payment's currency: the amount typed here is in it.
            accounts = moneyTiles.filter { it.currency == currency }, purchase = amount ?: 0L, currency = currency,
            onDismiss = { editRefund = false },
            onRemove = if (isRefund) ({ hasRefund = false; editRefund = false }) else null,
        ) { text, acc, day, who ->
            hasRefund = true
            refundText = text
            refundAccountId = acc
            refundDate = day.takeIf { it != date }
            refundNote = who
            editRefund = false
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = it / 86_400_000L }
                    pickDate = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }

    if (askLeave) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            title = { Text(stringResource(R.string.leave_title)) },
            text = { Text(stringResource(R.string.leave_text)) },
            confirmButton = { TextButton(onClick = { askLeave = false; onClose() }) { Text(stringResource(R.string.leave_yes)) } },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text(stringResource(R.string.leave_no)) } },
        )
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_entry_title)) },
            text = {
                val fees = data.linkedTo[existing.id].orEmpty().any { it.link == app.wallettracker.data.LinkKind.FEE }
                Text(stringResource(R.string.delete_entry_text) + if (fees) "\n\n" + stringResource(R.string.delete_with_fees) else "")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteTxn(existing.id)
                    confirmDelete = false
                    onClose()
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Big centred amount, the first thing on the screen. */
@Composable
private fun AmountInput(text: String, symbol: String, autoFocus: Boolean, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(autoFocus) { if (autoFocus) runCatching { focus.requestFocus() } }
    // The field spans the whole width so every digit always fits and stays visible.
    // The currency symbol is drawn as part of the text (smaller, dimmer) and the whole thing is centred;
    // long amounts use a smaller font.
    val fontSize = when {
        text.length <= 6 -> 48.sp
        text.length <= 8 -> 42.sp
        text.length <= 10 -> 36.sp
        else -> 30.sp
    }
    val style = MaterialTheme.typography.displayMedium.copy(
        fontSize = fontSize,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
    )
    val transformation = AmountPrefixTransformation(
        prefix = "$symbol ",
        prefixStyle = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = (fontSize.value * 0.6f).sp, fontWeight = FontWeight.Normal),
        placeholderColor = MaterialTheme.colorScheme.outline,
    )
    // Typed with the app's own pad (one separator, + and − for quick sums), not the phone's keyboard.
    app.wallettracker.ui.MoneyBasicField(
        value = text,
        onValueChange = { if (Money.isValidInput(it)) onChange(it) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).focusRequester(focus),
        textStyle = style,
        visualTransformation = transformation,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    )
}

/**
 * Shows "€ 12,50": the symbol is added only on screen (not to the typed value),
 * and an empty field shows a dimmed "0".
 */
private class AmountPrefixTransformation(
    private val prefix: String,
    private val prefixStyle: SpanStyle,
    private val placeholderColor: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val shown = buildAnnotatedString {
            withStyle(prefixStyle) { append(prefix) }
            if (text.isEmpty()) withStyle(SpanStyle(color = placeholderColor)) { append("0") } else append(text)
        }
        val offset = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = offset + prefix.length
            override fun transformedToOriginal(offset: Int): Int = (offset - prefix.length).coerceIn(0, text.length)
        }
        return TransformedText(shown, offset)
    }

    override fun equals(other: Any?): Boolean =
        other is AmountPrefixTransformation && other.prefix == prefix && other.prefixStyle == prefixStyle && other.placeholderColor == placeholderColor

    override fun hashCode(): Int = prefix.hashCode() * 31 + prefixStyle.hashCode()
}

/** Categories as a 4-column grid of round icons with names. */
@Composable
private fun CategoryGrid(categories: List<Category>, selected: Long?, onSelect: (Long) -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        categories.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { c ->
                    val isSel = c.id == selected
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(WShape.field)
                            .clickable { onSelect(c.id) }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IconBadge(CategoryIcons.get(c.icon), Color(c.color), size = 48.dp, filled = isSel)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            c.displayName(ctx),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The accounts as tiles, two per row, all the same size (the user's choice: tidy, not left lying around). */
@Composable
private fun AccountTiles(accounts: List<Account>, selected: Long?, onSelect: (Long) -> Unit) {
    ChoiceTiles(accounts, 2, isSelected = { it.id == selected }, onClick = { onSelect(it.id) }, centered = false) { a ->
        ColorDot(Color(a.color))
        Spacer(Modifier.width(10.dp))
        TileText(a.name, weighted = true)
    }
}

/**
 * The day: "Oggi", or another day from the calendar (that tile then shows it). No "Ieri" (the user's choice).
 * "Altro giorno" is twice as wide: it's the one that matters (the user's wish, 7 Dec 2026).
 */
@Composable
private fun DateTiles(date: Long, onPick: (Long) -> Unit, onCalendar: () -> Unit) {
    val today = LocalDate.now().toEpochDay()
    ChoiceTiles(listOf(today, MORE), 2, weights = listOf(1f, 2f), isSelected = { if (it == MORE) date != today else it == date }, onClick = { if (it == MORE) onCalendar() else onPick(it) }) { d ->
        if (d == today) TileText(stringResource(R.string.today))
        else {
            Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            TileText(if (date != today) Dates.short(date) else stringResource(R.string.date_other), weighted = true)
        }
    }
}

/**
 * The description (a field, as before), and under it entries with a similar description: one tap fills in
 * their category, sub-category and account. The suggestions are tiles like every other choice.
 */
@Composable
private fun NoteField(data: app.wallettracker.data.AppData, note: String, onNote: (String) -> Unit, suggestions: List<Suggest.Hit>, onSuggestion: (Suggest.Hit) -> Unit) {
    val ctx = LocalContext.current
    OutlinedTextField(
        value = note,
        onValueChange = onNote,
        label = { Text(stringResource(R.string.note)) },
        placeholder = { Text(stringResource(R.string.note_hint)) },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Notes, null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = WShape.field,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    AnimatedVisibility(suggestions.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.suggestions), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            ChoiceTiles(suggestions, 1, isSelected = { false }, onClick = onSuggestion, centered = false) { hit ->
                val c = data.categoryById[hit.categoryId]
                val s = hit.subcategoryId?.let { data.subcategoryById[it] }
                Icon(CategoryIcons.get(c?.icon), null, Modifier.size(18.dp), tint = Color(c?.color ?: 0xFF9E9E9E.toInt()))
                Spacer(Modifier.width(10.dp))
                TileText("${hit.note} · ${c?.displayName(ctx) ?: ""}" + (s?.let { " › ${it.label(ctx)}" } ?: ""), weighted = true)
            }
        }
    }
}

@Composable
private fun MoneyField(text: String, label: String, symbol: String, onChange: (String) -> Unit) {
    app.wallettracker.ui.MoneyField(
        value = text,
        onValueChange = { if (Money.isValidInput(it)) onChange(it) },
        label = { Text(label) },
        suffix = { Text(symbol) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = WShape.field,
    )
}

/**
 * One amount per account. The parts can never add up to more than the total,
 * and putting the whole amount on one account is flagged: that's not a split.
 */
@Composable
private fun SplitEditor(
    accounts: List<Account>,
    texts: MutableMap<Long, String>,
    total: Long,
    currency: String,
) {
    var overLimit by remember { mutableStateOf(false) }
    val assigned = texts.values.sumOf { Money.parse(it) ?: 0L }
    val filled = texts.values.count { (Money.parse(it) ?: 0L) > 0L }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDot(Color(a.color))
                Spacer(Modifier.width(10.dp))
                Text(a.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                app.wallettracker.ui.MoneyField(
                    value = texts[a.id] ?: "",
                    onValueChange = { v ->
                        if (Money.isValidInput(v)) {
                            val old = Money.parse(texts[a.id] ?: "") ?: 0L
                            val new = Money.parse(v) ?: 0L
                            // Making a part smaller is always allowed (the total may have been lowered after splitting it).
                            if (assigned - old + new > total && new > old) {
                                overLimit = true // refuse the input: it would exceed the expense
                            } else {
                                overLimit = false
                                texts[a.id] = v
                            }
                        }
                    },
                    enabled = total > 0,
                    placeholder = { Text("0") },
                    suffix = { Text(Money.symbol(a.currency)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.width(150.dp),
                    shape = WShape.field,
                )
            }
        }
        val left = total - assigned
        val (message, good) = when {
            total <= 0 -> stringResource(R.string.split_need_amount) to false
            overLimit -> stringResource(R.string.split_over, formatMoney(total, currency, false)) to false
            filled == 1 && left == 0L -> stringResource(R.string.split_one_account) to false
            left == 0L && filled >= 2 -> stringResource(R.string.split_ok) to true
            else -> stringResource(R.string.split_left, formatMoney(left, currency, false)) to false
        }
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (good) FontWeight.Normal else FontWeight.Medium,
            color = if (good) LocalExtraColors.current.income else MaterialTheme.colorScheme.error,
        )
    }
}

/** One more category of a bill divided into categories (the first one is the category chosen above). */
private data class PartRow(val categoryId: Long? = null, val subcategoryId: Long? = null, val text: String = "")

/** Keeps the rows when the phone is turned or Android closes the app in the background. */
private val partsSaver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<PartRow>, Any>(
    save = { rows -> listOf<Any>(0L) + rows.flatMap { listOf(it.categoryId ?: 0L, it.subcategoryId ?: 0L, it.text) } }, // 0: see textsSaver
    restore = { l -> mutableStateListOf<PartRow>().apply { l.drop(1).chunked(3).forEach { (c, s, t) -> add(PartRow((c as Long).takeIf { it != 0L }, (s as Long).takeIf { it != 0L }, t as String)) } } },
)

/**
 * The other categories of the bill, each with its amount; the first category (chosen above) gets
 * what's left, shown live, so the parts always add up to the total.
 */
@Composable
private fun PartsEditor(
    data: app.wallettracker.data.AppData,
    categories: List<app.wallettracker.data.Category>,
    rows: MutableList<PartRow>,
    firstShare: Long,
    total: Long,
    currency: String,
    firstCategory: Long?,
    firstSub: Long?,
    showErrors: Boolean,
) {
    val ctx = LocalContext.current
    val privacy = app.wallettracker.ui.theme.LocalPrivacy.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The first category: what's left of the total.
        val c = firstCategory?.let { data.categoryById[it] }
        val s = firstSub?.let { data.subcategoryById[it] }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("1.", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
            Text(
                c?.let { it.displayName(ctx) + (s?.let { x -> " › " + x.label(ctx) } ?: "") } ?: stringResource(R.string.parts_first_none),
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (c == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                formatMoney(firstShare.coerceAtLeast(0), currency, privacy), fontWeight = FontWeight.SemiBold,
                color = if (firstShare > 0 || total <= 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
        }
        rows.forEachIndexed { i, r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 2}.", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
                CompactCategoryField(
                    categories, data.subcategories, r.categoryId, r.subcategoryId, isError = showErrors, data = data, modifier = Modifier.weight(1f),
                ) { cat, sub -> rows[i] = r.copy(categoryId = cat, subcategoryId = sub) }
                Spacer(Modifier.width(8.dp))
                app.wallettracker.ui.MoneyField(
                    value = r.text,
                    onValueChange = { v -> if (Money.isValidInput(v)) rows[i] = r.copy(text = v) },
                    placeholder = { Text("0") },
                    suffix = { Text(Money.symbol(currency)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    isError = showErrors && (Money.parse(r.text) ?: 0L) <= 0L,
                    modifier = Modifier.width(118.dp),
                    shape = WShape.field,
                )
                IconButton(onClick = { rows.removeAt(i) }) { Icon(Icons.Rounded.Close, stringResource(R.string.delete)) }
            }
        }
        TextButton(onClick = { rows.add(PartRow()) }) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.parts_add))
        }
        Text(
            when {
                total <= 0 -> stringResource(R.string.split_need_amount)
                firstShare <= 0 -> stringResource(R.string.err_parts_sum)
                else -> stringResource(R.string.parts_first_gets, formatMoney(firstShare, currency, privacy))
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (total > 0 && firstShare > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
    }
}

// ---------------------------------------------------------------- linked fee / refund

/** What an entry is, in a few words: its store, else its sub-category or category, else its description. */
@Composable
private fun txTitle(data: app.wallettracker.data.AppData, t: app.wallettracker.data.Txn): String {
    val ctx = LocalContext.current
    return t.place.trim().ifEmpty {
        t.subcategoryId?.let { data.subcategoryById[it]?.label(ctx) } ?: t.categoryId?.let { data.categoryById[it]?.displayName(ctx) } ?: ""
    }.ifEmpty { t.note.trim() }.ifEmpty { kindLabel(ctx, t.kind) }
}

/**
 * "Collega a un altro movimento": first whether this entry is that purchase's fee or its refund, then the purchases
 * shown as in Movimenti (same rows, under their day), newest first, searchable. "Scollega" when already linked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkPickerSheet(
    data: app.wallettracker.data.AppData, exclude: Long?, current: app.wallettracker.data.LinkKind?,
    /** Money coming in can only be a refund: that's what it starts on. */
    income: Boolean,
    onDismiss: () -> Unit, onUnlink: () -> Unit,
    onPick: (Long, app.wallettracker.data.LinkKind) -> Unit,
) {
    val ctx = LocalContext.current
    var k by remember { mutableStateOf(current ?: if (income) app.wallettracker.data.LinkKind.REFUND else app.wallettracker.data.LinkKind.FEE) }
    var query by remember { mutableStateOf("") }
    val candidates = remember(data, query) {
        val q = query.trim()
        data.transactions.asSequence()
            .filter { it.id != exclude && it.kind == TxKind.EXPENSE && it.linkedTo == null }
            .filter { t ->
                q.isEmpty() || app.wallettracker.domain.TxFilter(query = q).matches(
                    t, { id -> id?.let { data.categoryById[it]?.displayName(ctx) } ?: "" }, { id -> id?.let { data.accountById[it]?.name } ?: "" },
                    { id -> id?.let { data.subcategoryById[it]?.allNames()?.joinToString(" ") } ?: "" },
                )
            }
            .take(60).toList()
    }
    val byDay = remember(candidates) { candidates.groupBy { it.date }.toList().sortedByDescending { it.first } }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.link_add_title), style = MaterialTheme.typography.titleLarge)
            if (current != null) app.wallettracker.ui.ListChoiceRow(Icons.Rounded.Close, stringResource(R.string.link_remove), false, accent = true, onClick = onUnlink)
            // What this entry is for the purchase picked below.
            ChoiceTiles(listOf(app.wallettracker.data.LinkKind.FEE, app.wallettracker.data.LinkKind.REFUND), 2, isSelected = { it == k }, onClick = { k = it }) { kk ->
                TileText(stringResource(if (kk == app.wallettracker.data.LinkKind.FEE) R.string.link_kind_fee else R.string.link_kind_refund), weighted = true)
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, shape = WShape.field, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.link_search_hint)) }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
            )
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                byDay.forEach { (day, list) ->
                    item(key = "d$day") {
                        Text(
                            Dates.dayHeader(ctx, day).let { h -> if (h.any { it.isDigit() }) h else "$h · ${Dates.short(day)}" },
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp),
                        )
                    }
                    items(list, key = { it.id }) { t -> app.wallettracker.ui.TxRow(t, data, onClick = { onPick(t.id, k) }, verticalPadding = 10.dp) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- payment platforms

/** A tile that isn't an item ("Tutti i viaggi…", "Aggiungi"). */
private const val MORE = -1L

/**
 * "Opzioni aggiuntive": a menu from the bottom with what's used less often, one slim row per option. The number pad
 * opens inside it (the amounts of a bill divided into categories).
 */
@Composable
private fun OptionsSheet(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    SmallSheet(stringResource(R.string.more_options), onDismiss) {
        content()
        Spacer(Modifier.height(16.dp))
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(52.dp), shape = WShape.button) { Text(stringResource(R.string.done)) }
    }
}

/** A sheet from the bottom with a title; it scrolls, and the number pad opens inside it. */
@Composable
private fun SmallSheet(title: String, onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        app.wallettracker.ui.InlineKeypad {
            // imePadding: the online shop is typed with the phone keyboard, which must not cover it.
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
                content()
            }
        }
    }
}

/** "Inviato a / Ricevuto da": nobody, the people in the app's own contacts, or a new one. */
@Composable
private fun PersonPickerSheet(people: List<app.wallettracker.data.Person>, personId: Long?, income: Boolean, onDismiss: () -> Unit, onNew: () -> Unit, onPick: (Long?) -> Unit) {
    SmallSheet(stringResource(if (income) R.string.person_received_from else R.string.person_sent_to), onDismiss) {
        app.wallettracker.ui.ListChoiceRow(Icons.Rounded.Close, stringResource(R.string.extra_none), personId == null) { onPick(null) }
        people.forEach { p -> app.wallettracker.ui.ListChoiceRow(Icons.Rounded.Person, p.name, personId == p.id) { onPick(p.id) } }
        app.wallettracker.ui.ListChoiceRow(Icons.Rounded.Add, stringResource(R.string.person_new), false, accent = true, onClick = onNew)
    }
}
/** Two buttons at the bottom of a small sheet: "Togli" (when there's something to take away) and "OK". */
@Composable
private fun SheetButtons(onRemove: (() -> Unit)?, okEnabled: Boolean, onOk: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onRemove != null) androidx.compose.material3.OutlinedButton(onClick = onRemove, modifier = Modifier.weight(1f).height(52.dp), shape = WShape.button) { Text(stringResource(R.string.remove_it)) }
        Button(onClick = onOk, enabled = okEnabled, modifier = Modifier.weight(1f).height(52.dp), shape = WShape.button) { Text(stringResource(R.string.ok)) }
    }
}

/**
 * "Commissione pagata": what the bank or the card charged on top of this payment. One tap on a % (the card's own
 * first, if it has one) or the amount typed; saved with the payment, in the Commissioni category.
 */
@Composable
private fun FeeSheet(
    currentText: String?, currentPct: Int?, cardPct: Double, purchase: Long, currency: String,
    onDismiss: () -> Unit, onRemove: (() -> Unit)?, onConfirm: (pct: Int?, text: String) -> Unit,
) {
    val cardTenths = cardPct.takeIf { it > 0 }?.let { kotlin.math.round(it * 10).toInt() }
    val pcts = (listOfNotNull(cardTenths) + listOf(10, 15, 20)).distinct()
    fun of(p: Int) = Money.toInput((purchase * p + 500) / 1000)
    var pct by remember { mutableStateOf(if (currentText != null) currentPct else cardTenths ?: 10) }
    var text by remember { mutableStateOf(currentText ?: (pct?.let { of(it) } ?: "")) }
    SmallSheet(stringResource(R.string.fee_row), onDismiss) {
        Text(stringResource(R.string.fee_sheet_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 12.dp))
        MoneyField(text, stringResource(R.string.extra_fee_amount), Money.symbol(currency)) { text = it; pct = null }
        Spacer(Modifier.height(10.dp))
        ChoiceTiles(pcts, pcts.size, isSelected = { it == pct }, onClick = { p -> pct = p; text = of(p) }) { p -> TileText("${app.wallettracker.ui.percentText(p / 10.0)}%") }
        SheetButtons(onRemove, okEnabled = (Money.parse(text) ?: 0L) > 0L) { onConfirm(pct, text) }
    }
}

/** "Rimborso ricevuto": money of this payment that came back; how much, on which account, which day, from whom. */
@Composable
private fun RefundSheet(
    currentText: String, account: Long?, day: Long, note: String, accounts: List<Account>, purchase: Long, currency: String,
    onDismiss: () -> Unit, onRemove: (() -> Unit)?, onConfirm: (text: String, account: Long?, day: Long, note: String) -> Unit,
) {
    var text by remember { mutableStateOf(currentText) }
    var acc by remember { mutableStateOf(account) }
    var d by remember { mutableLongStateOf(day) }
    var who by remember { mutableStateOf(note) }
    var picking by remember { mutableStateOf(false) }
    SmallSheet(stringResource(R.string.refund_row), onDismiss) {
        Text(stringResource(R.string.refund_sheet_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 12.dp))
        MoneyField(text, stringResource(R.string.extra_refund_amount), Money.symbol(currency)) { text = it }
        Spacer(Modifier.height(10.dp))
        ChoiceTiles(listOf(100, 50), 2, isSelected = { Money.parse(text) == purchase * it / 100 && purchase > 0 }, onClick = { p -> text = Money.toInput(purchase * p / 100) }) { p -> TileText(stringResource(if (p == 100) R.string.refund_all else R.string.refund_half)) }
        Spacer(Modifier.height(14.dp))
        FieldLabel(stringResource(R.string.extra_refund_to))
        Spacer(Modifier.height(8.dp))
        AccountTiles(accounts, acc) { acc = it }
        Spacer(Modifier.height(12.dp))
        app.wallettracker.ui.PickerField(stringResource(R.string.date), Dates.short(d), "", null, false, icon = Icons.Rounded.CalendarMonth) { picking = true }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = who, onValueChange = { who = it }, singleLine = true, shape = WShape.field, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.extra_refund_note)) }, placeholder = { Text(stringResource(R.string.extra_refund_note_hint)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        SheetButtons(onRemove, okEnabled = (Money.parse(text) ?: 0L) > 0L) { onConfirm(text, acc, d, who.trim()) }
    }
    if (picking) {
        val state = rememberDatePickerState(initialSelectedDateMillis = d * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { d = it / 86_400_000L }; picking = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }
}

/** A trip made on the spot from the entry (name and days; the rest can be added later from Grafici → Viaggi). */
@Composable
private fun NewTripDialog(day: Long, onDismiss: () -> Unit, onCreate: (name: String, from: Long, to: Long) -> Unit) {
    var name by remember { mutableStateOf("") }
    var from by remember { mutableLongStateOf(day) }
    var to by remember { mutableLongStateOf(day) }
    var picking by remember { mutableStateOf(0) } // 1 = from, 2 = to
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.trip_new)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true, shape = WShape.field, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.name)) }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                app.wallettracker.ui.PickerField(stringResource(R.string.trip_from), Dates.short(from), "", null, false, icon = Icons.Rounded.CalendarMonth) { picking = 1 }
                app.wallettracker.ui.PickerField(stringResource(R.string.trip_to), Dates.short(to), "", null, to < from, icon = Icons.Rounded.CalendarMonth) { picking = 2 }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && to >= from, onClick = { onCreate(name.trim(), from, to) }) { Text(stringResource(R.string.create)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    if (picking != 0) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (if (picking == 1) from else to) * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { picking = 0 },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { v -> val dd = v / 86_400_000L; if (picking == 1) { from = dd; if (to < dd) to = dd } else to = dd }
                    picking = 0
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = 0 }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }
}

// ---------------------------------------------------------------- repaying a credit / debt

/**
 * Under the "Salda un credito o un debito" row, once one is chosen: what's still due and what saving will do
 * (it leaves "Crediti e debiti", or how much will still be due).
 */
@Composable
private fun DebtNote(data: app.wallettracker.data.AppData, d: app.wallettracker.data.Debt, selfId: Long?, amount: Long, currency: String) {
    val privacy = app.wallettracker.ui.theme.LocalPrivacy.current
    val who = data.personById[d.personId]?.name ?: "?"
    // What's still due without this entry (when editing it, its own amount is not counted twice).
    val before = (d.amount - data.copy(transactions = data.transactions.filter { it.id != selfId }).debtPaid(d)).coerceAtLeast(0)
    val inDebtCurrency = if (currency == d.currency) amount else data.fx.fromMain(data.fx.toMain(amount, currency), d.currency)
    val left = (before - inDebtCurrency).coerceAtLeast(0)
    val owesMe = d.direction == app.wallettracker.data.DebtDirection.OWED_TO_ME
    Text(
        stringResource(if (owesMe) R.string.debt_repay_from else R.string.debt_repay_to, who) + " · " + formatMoney(before, d.currency, privacy) + ". " +
            (if (left == 0L) stringResource(R.string.debt_save_closes, who)
            else stringResource(if (owesMe) R.string.debt_save_left_owed else R.string.debt_save_left_owe, who, formatMoney(left, d.currency, privacy))),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 42.dp, top = 6.dp, bottom = 8.dp),
    )
}

/** Open credits (for money coming in) or debts (for money going out), to say this entry repays one; "Nessuno" when one is chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebtPickerSheet(data: app.wallettracker.data.AppData, kind: TxKind, onDismiss: () -> Unit, onNone: (() -> Unit)? = null, onPick: (Long) -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        if (onNone != null) Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
            app.wallettracker.ui.ListChoiceRow(Icons.Rounded.Close, stringResource(R.string.extra_none), false, accent = true, onClick = onNone)
        }
        DebtPickerList(data, kind, onPick)
    }
}

/** The list inside the sheet: one line per open credit (or debt). */
@Composable
internal fun DebtPickerList(data: app.wallettracker.data.AppData, kind: TxKind, onPick: (Long) -> Unit) {
    val wanted = if (kind == TxKind.INCOME) app.wallettracker.data.DebtDirection.OWED_TO_ME else app.wallettracker.data.DebtDirection.I_OWE
    val list = data.openDebts.filter { it.direction == wanted }
    val privacy = app.wallettracker.ui.theme.LocalPrivacy.current
    val extra = LocalExtraColors.current
    run {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(if (wanted == app.wallettracker.data.DebtDirection.OWED_TO_ME) R.string.debt_pick_credit else R.string.debt_pick_debt),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp),
            )
            if (list.isEmpty()) Text(stringResource(R.string.debt_pick_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Just what's needed (the user's choice): the name, what's due, and the phone or e-mail if there is one.
            list.forEach { d ->
                val person = data.personById[d.personId]
                val who = person?.name ?: "?"
                val contact = listOf(person?.phone.orEmpty(), person?.email.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
                val owesMe = d.direction == app.wallettracker.data.DebtDirection.OWED_TO_ME
                Row(
                    Modifier.fillMaxWidth().clip(WShape.small).clickable { onPick(d.id) }.padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val c = if (owesMe) extra.income else extra.expense
                    Box(Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Text(app.wallettracker.ui.initialOf(who), color = c, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(who, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (contact.isNotEmpty()) Text(contact, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(formatMoney(data.debtRemaining(d), d.currency, privacy), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = c)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- big link buttons, locked fee, fee/refund here

/** A fee's category, account, platform and day: the purchase's, shown with a lock (not editable). */
@Composable
private fun FeeLockedCard(data: app.wallettracker.data.AppData, parent: Txn) {
    val accName = (parent.accountId ?: parent.splits.maxByOrNull { it.amount }?.accountId)?.let { data.accountById[it]?.name } ?: "?"
    val via = parent.viaId?.let { data.platformById[it]?.name }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = WShape.card, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.Percent, LocalExtraColors.current.expense, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.fees), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.fee_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.Lock, stringResource(R.string.locked), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LockedLine(stringResource(R.string.paid_with), accName)
            if (via != null) LockedLine(stringResource(R.string.via), via)
            LockedLine(stringResource(R.string.date), Dates.short(parent.date))
            Text(stringResource(R.string.fee_locked_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LockedLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(110.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
