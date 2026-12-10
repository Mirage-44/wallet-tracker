@file:OptIn(ExperimentalMaterial3Api::class)

package app.wallettracker.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CurrencyBitcoin
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.wallettracker.R
import app.wallettracker.data.Coin
import app.wallettracker.data.CoinList
import app.wallettracker.data.CryptoPrices
import app.wallettracker.data.Holding
import app.wallettracker.ui.AppViewModel
import app.wallettracker.ui.Dates
import app.wallettracker.ui.ListChoiceRow
import app.wallettracker.ui.MoneyText
import app.wallettracker.ui.theme.WShape
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

fun cryptoPricesMessage(ctx: Context, r: AppViewModel.PricesResult): String? = when (r) {
    AppViewModel.PricesResult.UPDATED -> ctx.getString(R.string.crypto_prices_done)
    AppViewModel.PricesResult.TOR_DOWN -> ctx.getString(R.string.crypto_prices_tor_failed)
    AppViewModel.PricesResult.FAILED -> ctx.getString(R.string.crypto_prices_failed)
    AppViewModel.PricesResult.NOTHING_TO_UPDATE -> null
}

private fun decimalOrNull(text: String): String? =
    text.trim().replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }?.let { CryptoPrices.exact(it) }

@Composable
fun CryptoCoinsSection(vm: AppViewModel, coins: List<Holding>, onPriced: (List<Holding>) -> Unit = {}, onChange: (List<Holding>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Holding?>(null) }
    var fetching by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    Text(stringResource(R.string.crypto_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.crypto_coins), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    coins.forEach { h -> CoinRow(h) { editing = h } }
    OutlinedButton(onClick = { editing = Holding(0, "", "") }, shape = WShape.button, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Add, null)
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.crypto_add_coin))
    }
    OutlinedButton(
        onClick = {
            fetching = true
            scope.launch {
                val (priced, result) = vm.priceCoins(coins)
                fetching = false
                if (result == AppViewModel.PricesResult.UPDATED) {
                    onChange(priced)
                    onPriced(priced)
                }
                message = cryptoPricesMessage(ctx, result)
            }
        },
        enabled = !fetching && coins.any { it.downloadable },
        shape = WShape.button,
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        if (fetching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Icon(Icons.Rounded.CloudDownload, null)
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.crypto_update_prices))
    }
    Text(stringResource(R.string.crypto_prices_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

    editing?.let { h ->
        CoinSheet(
            h,
            taken = coins.map { it.symbol }.toSet() - h.symbol,
            search = vm::searchCoinsOnline,
            onDismiss = { editing = null },
            onRemove = { onChange(coins - h); editing = null },
            onSave = { new -> onChange(if (h.symbol.isEmpty()) coins + new else coins.map { if (it == h) new else it }); editing = null },
        )
    }
}

@Composable
private fun CoinRow(h: Holding, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${h.amount} ${h.symbol}", fontWeight = FontWeight.SemiBold)
            val day = Dates.short(Instant.ofEpochMilli(h.pricedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay())
            val price = when {
                h.priceEur == null && !h.inDownloadList -> stringResource(R.string.crypto_not_in_list)
                h.priceEur == null -> stringResource(R.string.crypto_no_price)
                h.priceTyped -> stringResource(R.string.crypto_price_typed, h.priceEur)
                else -> stringResource(R.string.crypto_price_downloaded, h.priceEur, h.priceSource.orEmpty(), day)
            }
            val name = CoinList.byId(h.trackedId)?.name?.takeIf { !it.equals(h.symbol, ignoreCase = true) }
            Text(listOfNotNull(name, price).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        h.valueCents?.let { MoneyText(it, "EUR") }
    }
}

/**
 * Adding or changing a coin (the user's wish, 10 Dec 2026): type a name or symbol and the app suggests coins from its
 * list (offline, biggest first); a coin it doesn't know can be looked up with "Search online" (only the typed text,
 * through Tor); and a coin can always be typed by hand, with its price.
 */
@Composable
private fun CoinSheet(
    h: Holding,
    taken: Set<String>,
    search: suspend (String) -> Pair<List<Coin>, AppViewModel.SearchResult>,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
    onSave: (Holding) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val isNew = h.symbol.isEmpty()
    var picked by remember { mutableStateOf(if (isNew) null else h.trackedId?.let { CoinList.byId(it) ?: Coin(it, h.symbol, h.symbol) }) }
    var query by remember { mutableStateOf(h.symbol) }
    var amount by remember { mutableStateOf(h.amount) }
    var price by remember { mutableStateOf(if (h.priceTyped) h.priceEur.orEmpty() else "") }
    var online by remember { mutableStateOf<List<Coin>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchMessage by remember { mutableStateOf<Int?>(null) }

    val sym = (picked?.symbol ?: query.trim()).uppercase()
    val linkedId = picked?.id ?: CoinList.idForSymbol(sym)
    val suggestions = if (picked == null && query.isNotBlank()) online ?: CoinList.search(query) else emptyList()
    // "Can't be downloaded" only once nothing matches: while there are suggestions, one of them is probably it.
    val typedByHand = picked == null && query.isNotBlank() && linkedId == null && suggestions.isEmpty()
    val symbolOk = sym.isNotEmpty() && sym.length <= 15 && sym.none { it.isWhitespace() }
    val amountOk = decimalOrNull(amount)
    val priceOk = price.isBlank() || decimalOrNull(price) != null
    val ok = symbolOk && sym !in taken && amountOk != null && priceOk

    fun pick(c: Coin) {
        picked = c
        query = c.symbol
        online = null
        searchMessage = null
    }

    fun save() {
        val typed = decimalOrNull(price)
        val kept = if (sym == h.symbol && linkedId == h.trackedId && !h.priceTyped) h else Holding(h.accountId, sym, "")
        onSave(
            when {
                typed != null -> kept.copy(symbol = sym, amount = amountOk!!, priceEur = typed, pricedAt = 0, priceSource = null, coinId = linkedId)
                h.priceTyped -> kept.copy(symbol = sym, amount = amountOk!!, priceEur = null, pricedAt = 0, priceSource = null, coinId = linkedId)
                else -> kept.copy(symbol = sym, amount = amountOk!!, coinId = linkedId)
            }
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(if (isNew) R.string.crypto_add_coin else R.string.crypto_edit_coin),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    picked = null
                    online = null
                    searchMessage = null
                },
                label = { Text(stringResource(R.string.crypto_coin_field)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                isError = symbolOk && sym in taken,
                supportingText = {
                    when {
                        symbolOk && sym in taken -> Text(stringResource(R.string.crypto_coin_taken))
                        picked != null -> Text(picked!!.name)
                        typedByHand -> Text(stringResource(R.string.crypto_manual_hint))
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                shape = WShape.field,
                modifier = Modifier.fillMaxWidth(),
            )
            if (picked == null && query.isNotBlank()) {
                suggestions.forEach { c ->
                    ListChoiceRow(Icons.Rounded.CurrencyBitcoin, c.name, selected = false, subtitle = c.symbol) { pick(c) }
                }
                when {
                    searching -> Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(stringResource(R.string.crypto_searching), style = MaterialTheme.typography.bodyMedium)
                    }
                    online == null && query.trim().length >= 2 ->
                        ListChoiceRow(Icons.Rounded.Public, stringResource(R.string.crypto_search_online, query.trim()), selected = false, accent = true) {
                            searching = true
                            searchMessage = null
                            val q = query.trim()
                            scope.launch {
                                val (found, result) = search(q)
                                searching = false
                                if (query.trim() != q) return@launch // typed on meanwhile
                                online = found
                                searchMessage = when (result) {
                                    AppViewModel.SearchResult.FOUND -> null
                                    AppViewModel.SearchResult.NOTHING -> R.string.crypto_search_none
                                    AppViewModel.SearchResult.TOR_DOWN -> R.string.crypto_search_tor_failed
                                    AppViewModel.SearchResult.FAILED -> R.string.crypto_search_failed
                                }
                                if (result != AppViewModel.SearchResult.FOUND && result != AppViewModel.SearchResult.NOTHING) online = null
                            }
                        }
                }
                searchMessage?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
            OutlinedTextField(
                amount, { amount = it }, label = { Text(stringResource(R.string.crypto_amount)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = WShape.field, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                price, { price = it }, label = { Text(stringResource(R.string.crypto_price_eur)) }, singleLine = true,
                supportingText = { Text(stringResource(if (typedByHand) R.string.crypto_price_manual_hint else R.string.crypto_price_eur_hint)) },
                isError = !priceOk,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = WShape.field, modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!isNew) TextButton(onClick = onRemove) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = ::save, enabled = ok, shape = WShape.button) { Text(stringResource(R.string.ok)) }
            }
        }
    }
}
