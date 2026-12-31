# Changelog

## 2.7.3

The app asks before something is lost.

- **Leaving an entry you haven't saved**: if you wrote something and close the page by mistake, the app asks first. An empty page, or an entry you only looked at, closes at once as before.
- **Dividing an expense twice**: if it's already divided, the app says with whom, so the same people don't end up owing you the money twice. You can still go on.
- **The app lock**: changing the PIN or turning the lock off asks for the current PIN.
- **Notifications**: a new switch in Settings → Privacy & security, "Hide names and amounts in notifications". Reminders then only say how many there are. It's off until you turn it on, and works with or without the app lock.
- No database change: your data and backups stay exactly as before.

## 2.7.2

A big check-up of the whole app. **If you use the app lock, please update.**

**App lock and safety**
- **The app lock is stronger**: while the PIN page shows, nothing of the app behind it can be reached. After five wrong PINs each new try has to wait, and the PIN is stored in a safer way (yours keeps working).
- The app locks again when you come back after minutes from a file picker, a call or a message. "Hide amounts on opening" now works at every opening.
- A damaged backup or bank file gives a clear message instead of closing the app, and can't leave it in a state where it doesn't start any more.
- In a backup folder that already holds a backup from another installation, that file is kept aside instead of being replaced.

**Amounts**
- **Transfers between accounts in different currencies** made by a recurring entry or a bank import are converted (100 € arrive as the right amount in the other currency, not as 100).
- **Net per currency**: a loss in one currency was shown with a plus sign.
- The same month adds up to the same total on every page, to the cent; a divided bill counts in each of its categories in Settings → Budget too; a sub-category's budget shows its own name.
- A credit or debt repaid in another currency closes, and stays closed when the exchange rate changes. Repaying proposes the right amount in the account's currency.
- A card's foreign-payment fee no longer stays on when you switch to cash or another account.
- Correcting an old transfer no longer brings back its old exchange rate. A new main currency converts the budgets too.
- Switching a paused recurring entry back on no longer adds all the missed ones.

**Bank statements**
- Two identical withdrawals on the same day are both kept. Importing last month's statement no longer warns about a wrong balance, and "Align with the bank" keeps what happened since.
- PDF amounts like "-R$ 20,00", balance rows inside a table, amounts whose direction is in another column, bank references that repeat, reversals in CAMT.053 files, several date formats and statements printed later are read correctly.
- Separate columns for money in and money out in more languages, and lines not booked yet, are recognised. If a file holds several accounts, the app says that only one is read.
- Ordinary card payments are no longer taken for cash withdrawals, and an expense no longer disappears because a similar transfer exists.
- The check finds a forgotten weekly payment, and no longer says a line was "set aside" when it wasn't.

**Less to lose, less to repeat**
- A double tap on "Save" saves once and goes back one page. Turning the phone, or Android closing the app in the background, no longer loses split amounts, trip limits, coins, budgets or a recurring entry being typed.
- Entries hidden by a search are no longer deleted together with the selected ones. Deleting a recurring entry asks first.
- Home shows the new month right away on the 1st, and the Home tab always leads to Home.
- An entry's details show the person and the credit or debt it repays.
- Long amounts get smaller instead of losing their last digits.
- Many texts corrected, in Italian and English.
- No database change: your data and backups stay exactly as before.

## 2.7.1

- **The statement check now explains the whole difference**: "Where the difference comes from" splits it into pieces that always add up to the cent: lines missing in the app, the same movement with a different amount, entries that are only in the app, last days' entries that may not be at the bank yet, and amounts the bank already counts without listing them.
- **Amounts the bank counts but doesn't list yet**: when one of your last entries is almost that amount, the app points at it, with the bank's amount next to yours. If it's exactly the same, it isn't reported as a difference.
- **The comparison goes up to the statement's own date**, not only to its last line, so entries typed after that line count too.
- **Fewer false alarms**: a card payment that reaches the bank days later is matched by the day it was really made; a bill and its fee on two lines match one entry (and the other way round); transfers are matched too; lines from before the account was in the app aren't called missing.
- **PDF statements with the amounts in the middle of the line** (followed by columns like notes or categories) are read correctly: 2.7.0 read them wrong. The "TOTAL" line at the end is used to make sure that no line is missing.
- Each entry pointed at shows its day and description.
- No database change: your data and backups stay exactly as before.

## 2.7.0

- **PDF statements**: "Check against a statement" and "Import bank statement" now open your bank's PDF too, not only CSV, Excel and the other bank formats. The app finds the dates, descriptions, amounts and balances on the page; the first time you confirm the columns, then it remembers that bank's layout.
- **It understands the usual layouts**: money in and out in one column, in two, or marked D/C, before or after the description; descriptions on several lines; dates without the year; the day written once above its lines or below them; several pages.
- **It checks itself**: when the lines read don't add up to the balances printed in the PDF, the app says so, because a line may be missing.
- **Locked PDFs**: if the bank protected the file, the app asks for its password. It's used only to open the file and never saved.
- A scan or a photo has no text to read, so it can't be used: the app tells you, instead of a generic error.
- Like every other file, the PDF is read on the phone only and nothing is sent. No new library or permission was added.
- The dates in the list of missing lines no longer touch the shop's name.
- No database change: your data and backups stay exactly as before.

## 2.6.1

- **The guide is up to date again**: several topics in Settings → App guide still told you to use buttons that are gone or have moved (the + and − keys on the number pad, "Fee or refund?", "Paid through", the switches that now sit in "More options"). They're rewritten to match the app as it is now.
- **Three new guide topics**: "Online purchases", "Money sent to or received from someone" and "Crypto: your coins".
- **Updated topics**: categories (the icon menu, "Ask who", new sub-categories from the category menu), charts (the currency menu, the People card, trips), the map (tap a country, the "Anywhere" row), people, accounts, and search and filters (city, store, online shop, people).
- **The privacy lines are correct again**: the welcome screen, Settings → About and the guide said the internet is used only for exchange rates. Since 2.4.0 the app can also download coin prices (only through Tor), and now they say so.
- No database change: your data and backups stay exactly as in 2.6.0.

## 2.6.0

- **Who the money went to or came from**: on money sent to others, gifts and money received, a "Sent to" / "Received from" field opens right under the category, where you pick someone from your contacts in the app (or add a new one). It's never required.
- **"Ask who" on any category**: it's on from the start for "Sent to others", birthday gifts, gifts received and the new income category **"Received from others"** (Family, Friends). Every category page has an "Ask who" switch, and every sub-category window too, your own categories included.
- **People in Charts**: a "People" card shows how much you sent to and received from each person in the chosen period; tap one to see their entries. The People page shows each person's totals too. Repayments of credits and debts with that person count as well.
- **"Paid through" is now part of the online shop**: the separate "Paid through" option (PayPal, iFood…) is gone, because the online shop already says where you bought. Entries that had one become "Bought online" with that name as the online shop; their store and city stay. Bank imports that recognise an online shop you've used fill it in, and the entries list can be filtered by online shop.
- **Online shop switch**: under the online shop, "Use «…»" shows the store you typed (e.g. Use «Libreria Lume») and copies it. It only appears when a store is typed.
- **Map: "Anywhere" instead of "Online"**: the map card's last row now shows only what you bought online with no country (a subscription, an app), as "Anywhere". A purchase where you picked a country counts in that country.
- **Map: tap a country to see how it splits**: under the country's total, each city with its amount, then "No specific city" for purchases in that country without a city (e.g. bought online from a shop there). The lines add up to the total, and each one opens its entries.
- The app's database gets one small addition (who, and which categories ask for it); your data is kept. Backups stay compatible both ways with 2.5.0 (older versions simply ignore the new parts).

## 2.5.0

- **New sub-categories on the fly**: the "+" in the category menu now asks whether you want a new category or a new sub-category. For a sub-category you pick which category it goes in, type its name, and it's selected in the entry you're writing.
- **Many more icons, and the right one by itself**: about 250 icons in groups (food, shopping, transport, home and bills, health and sport, fun, travel, money, people, tech…) in their own menu with a search, instead of a long grid. While you type a name, the app picks a fitting icon ("Taxi" or "Uber" → taxi, "Gym" → dumbbell); you can still choose another.
- **Spending by category in one currency**: a small menu next to the title shows everything in your main currency (the default), all in another of your currencies, or each amount as paid. Amounts that were converted start with "≈", and a short note says so.
- **Map: tap a country** away from the pins to see what you spent in the whole country, with its cities and what you bought online from a shop there (an online purchase with that country but no city). A country where you spent nothing does nothing, so a stray tap never opens anything. The entries list can now be filtered by country.
- **Online shop**: when you switch on "Bought online" (in "More options"), a box opens right under it for the online shop or website. A "Same as store" switch copies the store's name, for a shop's own website. Settings → Entries can make that switch start on. The online shop shows in the entry's details and is found by the search.
- The app's database gets one small addition (the online shop); your data is kept. Backups stay compatible both ways with 2.4.x (older versions simply ignore the online shop).

## 2.4.1

- **Coin search**: when you add a coin to a crypto account, type its name or symbol and the app suggests it from a built-in list of the 500 biggest coins (e.g. "bit" → Bitcoin, Bitcoin Cash…), with no internet. The app remembers exactly which coin you picked, so two coins with the same symbol are never mixed up.
- **"Search online"** for a coin the app doesn't know (a brand-new one, say): only the text you typed is sent, **only through Tor (Orbot)**, and only when you tap it. A coin can still be typed by hand with its price, as before.
- **Prices for many more coins**: "Update prices" now asks for the euro prices of the 500 biggest coins at once, still only through Tor. It's the same request for everyone, so it doesn't say which coins you hold. Prices come from CoinGecko (Kraken if CoinGecko fails). Only a coin you found online that isn't among those 500 is asked for by name, in one small extra request. Each update also refreshes the list of coins the app suggests, so a new coin that becomes popular appears by itself.
- **Account type**: a "Type" field with a dropdown list, under the account's name, instead of tapping the account's round icon. Crypto is listed just before Other.
- The coin editor is now a panel from the bottom, and each coin in the account shows its name (e.g. "Bitcoin") when the app knows it.
- The app's database gets one small addition (which coin exactly); your data is kept. Backups stay compatible both ways with 2.4.0.

## 2.4.0

Crypto accounts, contributed by GitH-Michael (pull request 7). Thank you!

- **Crypto accounts**: a new account type, "Crypto". You type how many coins you hold (e.g. 0.015 BTC), and their value counts in your balance in euro. Each coin shows its amount, its price (typed by you, or downloaded with its date) and its value.
- **Prices typed or downloaded**: type a coin's price yourself and nothing goes online. Leave it empty and "Update prices" downloads it, **only through Tor (Orbot), never directly**: from Kraken, or CoinGecko if Kraken fails. The request is always the same list of 8 coins (BTC, ETH, SOL, XMR, LINK, USDC, USDT, DAI), so it never says which coins you hold, and no wallet address is ever sent. Prices are also refreshed with "Update rates" and with the automatic rates schedule. Coins outside the list just need a typed price. The exchange-rate download works as before, with or without Tor.
- **Buying and selling are transfers**: a crypto account can only be the other side of a transfer (one amount, in the other account's currency), so buys and sells stay out of your spending charts. A transfer doesn't change the coin amounts by itself: after saving, the app offers to open the coins so you can update them.
- Crypto accounts are left out of imports, the statement check, settling credits and debts, refunds and recurring entries, which keep using your normal accounts.
- Backups now include the coins (backup format 9). Older backups still restore; a backup made by this version can't be restored by older versions.

## 2.3.2

- **Bigger number pad**: the digits are now by far the biggest keys (larger figures, three wide columns, smaller gaps), like a phone keyboard. Delete and ✓ sit in a narrow column on the right.
- **Date**: "Other day" is now the wide tile, "Today" the small one.
- **Online purchases without a country**: with "Bought online" on, the country box says "Anywhere" and no country is saved, which suits subscriptions and apps that work anywhere. A country can still be picked for an online shop that belongs to one country, and the store remembers it next time. A city typed for an online purchase is kept (e.g. a cinema ticket bought on its site). The country list starts with "Anywhere (no country)".
- Fixed: opening an online purchase saved without a country filled in the last country used, and saving it again added that country.

## 2.3.1

Fixes for exchange rates, contributed by GitH-Michael (pull requests 2–6). Thank you!

- **A currency with no exchange rate yet is left out of totals** instead of being counted as if it were the main currency (100 in another currency no longer adds 100 € to the total). The "≈" line is hidden for it, and the warning on Home now says "Not counted in the total: no exchange rate yet for …". Once the rate is set or updated, everything counts again. The same goes for charts, budgets, credits and debts, trips and the Excel export (those cells stay blank).
- **Changing the main currency to one with no rate** now clears the old rates (they can't be recalculated) instead of keeping them with the wrong meaning, and the confirm message says so.
- A rate of 0 or less is never saved, and a transfer can no longer turn another currency's rate into 0.
- **Restoring a backup** with a damaged exchange rate now skips just that rate instead of failing the whole restore.
- Settling a credit or debt in a currency with no rate leaves the amount empty for you to type, instead of guessing it.

## 2.3.0

- **A new "new entry" page**: everything is built from the same few pieces. The type of entry and the accounts are tiles of the same size (accounts two per row), the category and its sub-category are one field ("Food › Bar") with the description right under it, the date is "Today" or "Other day", and the place is the city with its country box and the store.
- **"More options"**: what's used less often is in one short list that opens from a button under the page. One slim row per option: trip, paid through, fee paid, refund received, bought online, divide into categories, split between accounts, link to another entry, settle a credit or debt. Each row says what's chosen and opens its own small list. What's in use is shown under the button, so nothing set is ever hidden.
- **Fee and refund on the same payment**: both can now be added to a new payment and are saved with it.
- **New trip from an entry**: "New trip" in the trip list makes one on the spot (name and days), without leaving the entry. The trip list is compact and searchable.
- **Link to another entry**: the purchases are shown as in the Entries list, under their day, with a search.
- **Trips moved into Charts**: the bottom bar is now Home, Entries and Charts. Charts shows the trips of the chosen period under the map, with "All trips" and "New trip".
- **Map**: back to the theme's greys, with thin, readable names that keep clear of the pins. New pins in the theme's colour, with a soft glow, bigger where you spent more.
- **Number pad**: bigger digits, no more + / − / 00 keys, and it slides away when closed.
- "Bought online" takes less room, and the edit button next to the payment platforms is gone (they are managed in Settings).

## 2.2.0

- **Amounts in the currency you paid in**: everywhere (lists, Home, credits and debts, the map, Charts, trips) an amount shows in its own currency, with the main-currency equivalent small below. Totals that mix currencies show the main-currency total, with each currency below. The equivalent can be turned off in Settings → Currencies.
- **Political world map**: countries in different colours, borders, states, regions and provinces, and city names that appear as you zoom in. Pins mark the cities where you spent; pins close together join into a numbered group that opens when tapped. Double tap to zoom. Still fully offline.
- **Check against a bank statement**: open a statement and the app compares it with an account. It shows the bank's balance next to the app's, the lines missing in the app (added in one go) and entries the bank doesn't show.
- **The app's own number pad** for amounts: only one decimal separator (the app language's), plus + and − for quick sums.
- **"Bought online" is now a switch**: the city and country stay, e.g. a phone top-up bought online keeps its country, and a cinema ticket bought on its website keeps the cinema's city.
- City suggestions: big cities are found even when the Country box is set to another country. Picking a suggestion closes the list.
- Store suggestions appear from the 3rd character typed, under the field, and close when one is picked.
- Choosing a trip for an entry now opens a sheet of trip cards (the trip of that day comes first).
- Fee or refund: three buttons instead of a small menu.
- Smoother screen transitions, cards that react when pressed, and an animated total on the Home.

## 2.1.0

- **Trips**: a new "Trips" tab. A trip has a city, dates, a budget and limits for each category; its page shows what you spent (in total, per day and per category) and its own list of entries. Trip entries also appear in the main list with a ✈ mark, and a filter hides them.
- **Where you spent**: in a new entry, the city (suggestions from 150,000+ towns, offline), a small Country box that remembers the last one, an "Online" switch for online purchases, and the store name below.
- **World map** in Charts: the cities where you spent, sized by amount; tap one to see its total and open its entries. Full-screen map with zoom. A city the app doesn't know is placed once by tapping the map.
- **One payment, several categories**: divide a receipt among categories and sub-categories; charts and budgets count each part in its own category.
- **Credits paid back**: marking a credit as paid now records the money that came in, on the account you choose. Credits already marked as paid without an entry can be recorded from "Show settled".
- Excel export: new columns for city, country, trip and the parts of a divided payment.
- Guide and tours updated for the new features.
- Backups made with this version can't be opened by older versions.

## 2.0.2

- **A tour for every tab**: Entries, Charts and Settings now have their own quick tour, shown the first time you open them (Settings scrolls by itself to each part). All tours can be replayed from Settings → Guide.
- **Nicer tours**: each step has its own icon, "Step 3 of 8", progress dots, a pointer to the highlighted control, a soft pulse around it, and smooth movement from one control to the next.
- The guide's Charts explanation now matches the screen (the bars show spending over time).
- Screenshots on the project page are now in English.

## 2.0.1 — first public release

- **Quick tour**: the first time you open the Home, a short tour highlights each control and explains what it does. Replay it any time from Settings → Guide.
- **App guide** in Settings: every part of the app explained step by step, with a search ("What do you want to do?") and an "Open" button that takes you to the right screen.
- **Source code** link in Settings → About.

## 2.0.0

Wallet Tracker becomes free and open-source software (GPL-3.0).

- **Bank statements from any bank**: CSV and Excel files with automatic column detection (confirmed once per layout, then remembered), plus OFX/QFX, QIF, CAMT.053 and MT940. Transfers between your own accounts are recognised; already-imported lines are skipped.
- **Privacy**: a first-setup welcome explaining what the app does and doesn't do; Android cloud backup and phone-to-phone transfer disabled for the app's data; the app locks whenever it leaves the screen.
- **Fees** belong to their purchase: locked category "Commissioni", same account, date and platform as the purchase; deleting the purchase deletes its fee.
- **"Fee or refund?"** right in the new-expense screen: saved together with the payment.
- **Filters** with drop-down menus: categories and sub-categories, places, platforms, people, links.
- **Search in Settings**, including the settings inside sub-pages.
- **Home editor**: your real Home panels, moved by dragging, resized (small / normal / large) and hidden.
- General default sub-categories for new users.

## 1.0 – 1.9 — private development

Accounts in any currency, expenses/income/transfers, split payments, categories and sub-categories with Italian/English names, budgets, savings goals, recurring bills and reminders, credits and debts with an address book, places, payment platforms, linked fees and refunds, charts and monthly summary, search, five themes, app lock, backups, Excel export, exchange rates from the ECB and the UN (optionally through Tor).
