package app.wallettracker.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import app.wallettracker.R
import java.text.Normalizer

/**
 * Icon names stored in the database, mapped to the icons drawn on screen, in groups for the icon menu.
 * Each icon has words (Italian, English, a few Portuguese and well-known brands) so that typing a name
 * suggests the right icon ("Uber" → taxi). Keys already in use must never change: they're in the database.
 */
object CategoryIcons {
    class Group(@StringRes val title: Int, val keys: List<String>)

    /** [words] are only worked out when somebody looks for an icon: doing it for all of them took 70 ms at every start of the app. */
    private class Item(val key: String, val vector: ImageVector, text: String, val order: Int) {
        val words: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) { text.split(',').map { norm(it) }.filter { it.isNotEmpty() } }
    }

    private val items = ArrayList<Item>()
    private val groupList = ArrayList<Group>()

    private fun group(@StringRes title: Int, vararg list: Triple<String, ImageVector, String>) {
        groupList += Group(title, list.map { it.first })
        for ((key, vector, words) in list) {
            items += Item(key, vector, words, items.size)
        }
    }

    private fun e(key: String, vector: ImageVector, words: String) = Triple(key, vector, words)

    init {
        group(
            R.string.icons_food,
            e("restaurant", Icons.Rounded.Restaurant, "ristorante, restaurant, cibo, food, mangiare, eat, pranzo fuori, cena fuori, comida, restaurante"),
            e("cafe", Icons.Rounded.LocalCafe, "caffe, cafe, coffee, bar caffe, cappuccino, colazione al bar, starbucks"),
            e("coffee", Icons.Rounded.Coffee, "caffe a casa, coffee, espresso, moka, capsule, nespresso"),
            e("bar", Icons.Rounded.LocalBar, "bar, drink, drinks, cocktail, aperitivo, spritz, bebida, balada drink"),
            e("wine", Icons.Rounded.WineBar, "vino, wine, enoteca, vinho, cantina"),
            e("beer", Icons.Rounded.SportsBar, "birra, beer, pub, cerveja, chopp"),
            e("liquor", Icons.Rounded.Liquor, "alcol, alcolici, liquori, liquor, spirits, alcohol, superalcolici"),
            e("pizza", Icons.Rounded.LocalPizza, "pizza, pizzeria"),
            e("fastfood", Icons.Rounded.Fastfood, "fast food, fastfood, hamburger, burger, panino, mcdonald, burger king, kfc, subway panini, lanche"),
            e("lunch", Icons.Rounded.LunchDining, "pranzo, lunch, almoco, mensa"),
            e("dinner", Icons.Rounded.DinnerDining, "cena, dinner, pasta, jantar"),
            e("breakfast", Icons.Rounded.BreakfastDining, "colazione, breakfast, cafe da manha, toast"),
            e("brunch", Icons.Rounded.BrunchDining, "brunch, aperitivo cena"),
            e("bakery", Icons.Rounded.BakeryDining, "panetteria, forno, pane, bakery, bread, cornetto, croissant, padaria, pasticceria, pastry"),
            e("ramen", Icons.Rounded.RamenDining, "ramen, sushi, giapponese, japanese, cinese, chinese, asiatico, asian, poke, noodles"),
            e("kebab", Icons.Rounded.KebabDining, "kebab, street food, piadina, spiedini"),
            e("icecream", Icons.Rounded.Icecream, "gelato, gelateria, ice cream, icecream, sorvete, acai, dolci, sweets"),
            e("cake", Icons.Rounded.Cake, "torta, cake, compleanno, birthday, aniversario, bolo"),
            e("delivery", Icons.Rounded.DeliveryDining, "consegna, delivery, a domicilio, ifood, rappi, glovo, deliveroo, just eat, uber eats, takeaway, asporto"),
            e("groceries", Icons.Rounded.LocalGroceryStore, "spesa, alimentari, groceries, grocery, supermarket, supermercato, mercado, supermercado, feira, frutta, verdura"),
            e("kitchen", Icons.Rounded.Kitchen, "cucina, kitchen, frigo, fridge, elettrodomestici, cozinha"),
            e("fish", Icons.Rounded.SetMeal, "pesce, fish, pescheria, seafood, frutti di mare, peixe"),
            e("tea", Icons.Rounded.EmojiFoodBeverage, "te, tea, tisana, bevande, beverages, succo, juice, cha"),
        )
        group(
            R.string.icons_shopping,
            e("cart", Icons.Rounded.ShoppingCart, "spesa, carrello, cart, supermercato, supermarket, shopping, acquisti, compras"),
            e("shopping", Icons.Rounded.ShoppingBag, "shopping, acquisti, negozi, shop, compras, amazon, shein, aliexpress, temu"),
            e("basket", Icons.Rounded.ShoppingBasket, "cestino, basket, mercato, market, feira, minimarket"),
            e("store", Icons.Rounded.Store, "negozio, store, shop, loja, bottega"),
            e("storefront", Icons.Rounded.Storefront, "vetrina, outlet, emporio, mercatino, bazar"),
            e("mall", Icons.Rounded.LocalMall, "centro commerciale, mall, shopping center, shopping mall"),
            e("clothes", Icons.Rounded.Checkroom, "vestiti, abbigliamento, clothes, clothing, roupas, moda, fashion, magliette, zara, h&m"),
            e("shoes", Icons.Rounded.Hiking, "scarpe, shoes, sneakers, calzature, sapatos, tenis"),
            e("diamond", Icons.Rounded.Diamond, "gioielli, jewelry, jewellery, anello, ring, gioielleria, joias, oro, gold"),
            e("watch", Icons.Rounded.Watch, "orologio, watch, smartwatch, relogio, accessori"),
            e("gift", Icons.Rounded.CardGiftcard, "regali, regalo, gift, gifts, presente, presentes, natale, christmas"),
            e("redeem", Icons.Rounded.Redeem, "buono, gift card, voucher, coupon, giftcard"),
            e("sell", Icons.Rounded.Sell, "vendite, vendita, sale, sell, venda"),
            e("offer", Icons.Rounded.LocalOffer, "offerte, sconti, saldi, deals, discount, promo, promocao"),
            e("laundry", Icons.Rounded.LocalLaundryService, "lavanderia, laundry, bucato, lavatrice, lavanderia self, lavar roupa"),
            e("drycleaning", Icons.Rounded.DryCleaning, "tintoria, dry cleaning, sartoria, tailor, costureira"),
            e("furniture", Icons.Rounded.Chair, "mobili, furniture, arredamento, ikea, sedia, moveis"),
            e("sofa", Icons.Rounded.Weekend, "divano, sofa, salotto, living room, sofa"),
            e("florist", Icons.Rounded.LocalFlorist, "fiori, fioraio, flowers, florist, piante, plants, flores, giardino"),
            e("package", Icons.Rounded.Inventory2, "pacchi, pacco, package, parcel, scatole, boxes, ordini, orders"),
            e("shipping", Icons.Rounded.LocalShipping, "spedizione, spedizioni, shipping, corriere, courier, trasloco, moving, frete, correios"),
        )
        group(
            R.string.icons_transport,
            e("bus", Icons.Rounded.DirectionsBus, "trasporti, transport, bus, autobus, pullman, onibus, mezzi pubblici, public transport, biglietto bus"),
            e("car", Icons.Rounded.DirectionsCar, "auto, macchina, car, carro, automobile, veicolo, vehicle"),
            e("taxi", Icons.Rounded.LocalTaxi, "taxi, uber, 99, cab, lyft, free now, cabify, corsa, ride, passaggio"),
            e("train", Icons.Rounded.Train, "treno, train, trem, trenitalia, italo, ferrovia, railway"),
            e("subway", Icons.Rounded.Subway, "metro, metropolitana, subway, underground, tube, metro"),
            e("tram", Icons.Rounded.Tram, "tram, bonde, light rail, filobus"),
            e("bike", Icons.Rounded.PedalBike, "bici, bicicletta, bike, bicycle, bicicleta, bike sharing"),
            e("motorbike", Icons.Rounded.TwoWheeler, "moto, motorino, motorbike, motorcycle, scooter moto, vespa, motocicleta"),
            e("scooter", Icons.Rounded.ElectricScooter, "monopattino, e-scooter, scooter elettrico, lime, bird, patinete"),
            e("fuel", Icons.Rounded.LocalGasStation, "benzina, carburante, fuel, gas, gasolina, diesel, gasolio, petrol, combustivel, posto"),
            e("evstation", Icons.Rounded.EvStation, "ricarica auto, ricarica elettrica, ev charging, charging station, colonnina"),
            e("electriccar", Icons.Rounded.ElectricCar, "auto elettrica, electric car, tesla, ev"),
            e("parking", Icons.Rounded.LocalParking, "parcheggio, parking, sosta, estacionamento, zona blu"),
            e("garage", Icons.Rounded.Garage, "garage, box auto, rimessa, garagem"),
            e("road", Icons.Rounded.AddRoad, "pedaggio, autostrada, toll, highway, pedagio, strada, road"),
            e("traffic", Icons.Rounded.Traffic, "multe, multa, fine, ticket multa, semaforo, traffic"),
            e("carrental", Icons.Rounded.CarRental, "noleggio auto, car rental, rent a car, aluguel de carro, hertz, avis, car sharing"),
            e("carrepair", Icons.Rounded.CarRepair, "meccanico, officina, mechanic, car repair, tagliando, revisione, gomme, tires, mecanico"),
            e("carwash", Icons.Rounded.LocalCarWash, "autolavaggio, car wash, lava jato, lavaggio auto"),
            e("boat", Icons.Rounded.DirectionsBoat, "traghetto, ferry, nave, barca, boat, ship, balsa, aliscafo"),
            e("sailing", Icons.Rounded.Sailing, "vela, sailing, barca a vela, sailboat"),
            e("shuttle", Icons.Rounded.AirportShuttle, "navetta, shuttle, van, transfer, minibus"),
            e("walk", Icons.AutoMirrored.Rounded.DirectionsWalk, "a piedi, walk, walking, camminata, passeggiata"),
            e("commute", Icons.Rounded.Commute, "pendolare, commute, abbonamento trasporti, pass, bilhete unico"),
            e("flight", Icons.Rounded.Flight, "voli, volo, aereo, flight, flights, plane, aviao, voo, ryanair, easyjet, latam, gol, azul, ita airways"),
        )
        group(
            R.string.icons_home,
            e("home", Icons.Rounded.Home, "casa, home, abitazione, lar, domestico"),
            e("house", Icons.Rounded.House, "affitto, rent, mutuo, mortgage, aluguel, condominio, immobile"),
            e("apartment", Icons.Rounded.Apartment, "appartamento, apartment, flat, condominio, apartamento, predio"),
            e("bed", Icons.Rounded.Bed, "letto, bed, camera, bedroom, materasso, mattress, cama"),
            e("key", Icons.Rounded.Key, "chiavi, keys, key, cauzione, deposit, fabbro, locksmith, chaveiro"),
            e("receipt", Icons.Rounded.Receipt, "bollette, bolletta, bills, bill, utenze, utilities, contas, fatture, invoice"),
            e("bolt", Icons.Rounded.Bolt, "luce, elettricita, electricity, energia, energy, power, luz, enel"),
            e("gas", Icons.Rounded.GasMeter, "gas casa, gas metano, metano, natural gas, gas bill, botijao, bombola"),
            e("water", Icons.Rounded.WaterDrop, "acqua, water, agua, idrico, saneamento"),
            e("fire", Icons.Rounded.LocalFireDepartment, "riscaldamento, heating, legna, firewood, caldaia, boiler, aquecimento"),
            e("heating", Icons.Rounded.Thermostat, "termostato, thermostat, temperatura, clima"),
            e("ac", Icons.Rounded.AcUnit, "aria condizionata, condizionatore, air conditioning, ar condicionado, freddo"),
            e("solar", Icons.Rounded.SolarPower, "pannelli solari, solar, fotovoltaico, energia solare"),
            e("wifi", Icons.Rounded.Wifi, "internet, wifi, fibra, fiber, broadband, adsl, rete, net"),
            e("router", Icons.Rounded.Router, "router, modem, connessione, provider"),
            e("tv", Icons.Rounded.Tv, "tv, televisione, television, televisao, canone, cable tv"),
            e("phone", Icons.Rounded.Smartphone, "telefono, cellulare, phone, mobile, smartphone, ricarica, sim, celular, piano telefonico, iliad, vivo, tim, claro"),
            e("trash", Icons.Rounded.Delete, "rifiuti, spazzatura, tari, trash, garbage, waste, lixo"),
            e("cleaning", Icons.Rounded.CleaningServices, "pulizie, pulizia, cleaning, detersivi, detergents, colf, cleaner, faxina, diarista, limpeza"),
            e("plumbing", Icons.Rounded.Plumbing, "idraulico, plumber, plumbing, encanador, tubature"),
            e("electrical", Icons.Rounded.ElectricalServices, "elettricista, electrician, impianto elettrico, eletricista"),
            e("handyman", Icons.Rounded.Handyman, "riparazioni, repairs, manutenzione, maintenance, lavori, bricolage, diy, reforma"),
            e("tools", Icons.Rounded.Build, "attrezzi, tools, ferramenta, hardware store, utensili, ferramentas"),
            e("lightbulb", Icons.Rounded.Lightbulb, "lampadine, lampadina, light bulb, illuminazione, lighting, idee, ideas"),
            e("shower", Icons.Rounded.Shower, "bagno, bathroom, doccia, shower, banheiro"),
            e("yard", Icons.Rounded.Yard, "giardino, garden, giardinaggio, gardening, orto, jardim"),
            e("roofing", Icons.Rounded.Roofing, "tetto, roof, ristrutturazione, renovation, edilizia, obra"),
            e("iron", Icons.Rounded.Iron, "stiro, ironing, ferro da stiro, passar roupa"),
            e("microwave", Icons.Rounded.Microwave, "microonde, microwave, elettrodomestico, appliance"),
        )
        group(
            R.string.icons_health,
            e("health", Icons.Rounded.LocalHospital, "salute, health, ospedale, hospital, sanita, saude, clinica, clinic"),
            e("doctor", Icons.Rounded.MedicalServices, "medico, dottore, doctor, visita, visite, checkup, consulta, specialista, dentista, dentist"),
            e("pharmacy", Icons.Rounded.LocalPharmacy, "farmacia, pharmacy, drugstore, drogaria, parafarmacia"),
            e("medication", Icons.Rounded.Medication, "medicine, medicinali, farmaci, medication, pills, pillole, remedios, vitamine, vitamins"),
            e("healing", Icons.Rounded.Healing, "cerotti, cure, terapia, therapy, fisioterapia, physiotherapy, fisio, osteopata"),
            e("vaccines", Icons.Rounded.Vaccines, "vaccino, vaccini, vaccine, analisi, esami, blood test, exames, iniezione"),
            e("heartmonitor", Icons.Rounded.MonitorHeart, "cardiologo, cuore, heart, esami clinici, check up"),
            e("psychology", Icons.Rounded.Psychology, "psicologo, psicologa, psychologist, terapia psicologica, therapy, psicoterapia, mental health"),
            e("emergency", Icons.Rounded.Emergency, "emergenza, emergency, pronto soccorso, urgencia, ambulanza"),
            e("glasses", Icons.Rounded.Visibility, "occhiali, glasses, ottico, optician, lenti, lenses, oculista, oculos"),
            e("elderly", Icons.Rounded.Elderly, "anziani, elderly, nonni, grandparents, badante, caregiver, idosos"),
            e("accessible", Icons.Rounded.Accessible, "disabilita, disability, accessibility, assistenza"),
            e("spa", Icons.Rounded.Spa, "spa, benessere, wellness, massaggio, massage, terme, relax, massagem"),
            e("meditation", Icons.Rounded.SelfImprovement, "yoga, meditazione, meditation, pilates, mindfulness"),
            e("beauty", Icons.Rounded.Face, "bellezza, beauty, cosmetici, cosmetics, trucco, makeup, skincare, estetista, beleza, sephora"),
            e("haircut", Icons.Rounded.ContentCut, "parrucchiere, barbiere, haircut, barber, hairdresser, capelli, cabeleireiro, barbearia, taglio"),
            e("soap", Icons.Rounded.Soap, "igiene, hygiene, sapone, soap, shampoo, cura personale, personal care, higiene"),
            e("sanitizer", Icons.Rounded.Sanitizer, "disinfettante, sanitizer, gel, pulizia mani"),
            e("fitness", Icons.Rounded.FitnessCenter, "palestra, gym, fitness, sport, allenamento, workout, academia, smart fit, crossfit, abbonamento palestra"),
            e("run", Icons.AutoMirrored.Rounded.DirectionsRun, "corsa, running, run, maratona, marathon, corrida, jogging"),
            e("cycling", Icons.AutoMirrored.Rounded.DirectionsBike, "ciclismo, cycling, mountain bike, spinning"),
            e("pool", Icons.Rounded.Pool, "piscina, pool, nuoto, swimming, natacao"),
            e("soccer", Icons.Rounded.SportsSoccer, "calcio, calcetto, soccer, football, futebol, futsal, partita"),
            e("tennis", Icons.Rounded.SportsTennis, "tennis, padel, beach tennis, racchetta"),
            e("basketball", Icons.Rounded.SportsBasketball, "basket, basketball, pallacanestro, basquete"),
            e("volleyball", Icons.Rounded.SportsVolleyball, "pallavolo, volley, volleyball, volei, beach volley"),
            e("martialarts", Icons.Rounded.SportsMartialArts, "arti marziali, martial arts, karate, judo, boxe, boxing, jiu jitsu, muay thai, kickboxing"),
            e("golf", Icons.Rounded.GolfCourse, "golf"),
            e("ski", Icons.Rounded.DownhillSkiing, "sci, ski, skiing, skipass, montagna inverno, settimana bianca"),
            e("snowboard", Icons.Rounded.Snowboarding, "snowboard, snowboarding"),
            e("surf", Icons.Rounded.Surfing, "surf, surfing, kitesurf, windsurf, prancha"),
            e("kayak", Icons.Rounded.Kayaking, "kayak, canoa, canoe, rafting, sup, paddle"),
        )
        group(
            R.string.icons_fun,
            e("party", Icons.Rounded.Celebration, "feste, festa, party, celebrazioni, celebration, evento, eventi, events, aniversario"),
            e("nightlife", Icons.Rounded.Nightlife, "discoteca, club, clubbing, nightlife, serata, rave, techno, balada, boate, night"),
            e("ticket", Icons.Rounded.LocalActivity, "biglietti, biglietto, ticket, tickets, ingresso, entrance, entrada, ingressos"),
            e("festival", Icons.Rounded.Festival, "festival, fiera, circo, circus, sagra"),
            e("movie", Icons.Rounded.Movie, "cinema, film, movie, movies, filme, netflix, prime video, disney, hbo, max, streaming video"),
            e("livetv", Icons.Rounded.LiveTv, "streaming, abbonamenti tv, dazn, sky, now tv, globoplay, youtube premium, twitch"),
            e("subscriptions", Icons.Rounded.Subscriptions, "abbonamenti, abbonamento, subscriptions, subscription, assinaturas, assinatura, ricorrenti"),
            e("music", Icons.Rounded.MusicNote, "musica, music, canzoni, songs, spotify, apple music, deezer, tidal, soundcloud, beatport, concerti"),
            e("headphones", Icons.Rounded.Headphones, "cuffie, headphones, audio, fones, auricolari, earbuds"),
            e("album", Icons.Rounded.Album, "vinili, vinile, vinyl, dischi, records, cd, disco, discos"),
            e("equalizer", Icons.Rounded.Equalizer, "dj, produzione, production, studio, mixer, plugin, sintetizzatore, synth, attrezzatura musicale, music gear"),
            e("speaker", Icons.Rounded.Speaker, "casse, speaker, speakers, impianto audio, sound system, caixa de som"),
            e("mic", Icons.Rounded.Mic, "microfono, mic, microphone, karaoke, podcast, canto, singing"),
            e("piano", Icons.Rounded.Piano, "pianoforte, piano, strumenti, instruments, tastiera musicale, lezioni di musica, music lessons, chitarra, guitar"),
            e("radio", Icons.Rounded.Radio, "radio"),
            e("theater", Icons.Rounded.TheaterComedy, "teatro, theater, theatre, spettacolo, show, opera, stand up, comedy"),
            e("museum", Icons.Rounded.Museum, "museo, museum, mostra, exhibition, galleria, gallery, museu, exposicao"),
            e("attractions", Icons.Rounded.Attractions, "luna park, parco divertimenti, amusement park, giostre, attrazioni, attractions, parque"),
            e("park", Icons.Rounded.Park, "parco, park, natura, nature, picnic, zoo"),
            e("games", Icons.Rounded.SportsEsports, "giochi, videogiochi, games, gaming, videogames, steam, playstation, xbox, nintendo, jogos"),
            e("videogame", Icons.Rounded.VideogameAsset, "console, controller, joystick, game pass, ps plus"),
            e("puzzle", Icons.Rounded.Extension, "puzzle, giochi da tavolo, board games, hobby, hobbies, lego"),
            e("toys", Icons.Rounded.Toys, "giocattoli, toys, brinquedos"),
            e("casino", Icons.Rounded.Casino, "scommesse, betting, casino, lotto, lotteria, lottery, gratta e vinci, poker, apostas"),
            e("book", Icons.Rounded.AutoStories, "libri, libro, books, book, lettura, reading, livros, kindle, ebook, fumetti, comics"),
            e("library", Icons.Rounded.LocalLibrary, "biblioteca, library, studio, studying"),
            e("newspaper", Icons.Rounded.Newspaper, "giornali, giornale, newspaper, news, riviste, magazines, jornal, revista, edicola"),
            e("camera", Icons.Rounded.PhotoCamera, "foto, fotografia, photo, photography, camera, macchina fotografica, stampa foto"),
            e("palette", Icons.Rounded.Palette, "arte, art, pittura, painting, design, creativita, artes"),
            e("brush", Icons.Rounded.Brush, "colori, pennelli, belle arti, disegno, drawing, craft, artigianato"),
            e("trophy", Icons.Rounded.EmojiEvents, "premi, premio, prize, award, gare, competizioni, tornei, tournament"),
            e("smoking", Icons.Rounded.SmokingRooms, "sigarette, tabacco, tabaccheria, cigarettes, tobacco, smoking, svapo, vape, cigarro"),
        )
        group(
            R.string.icons_travel,
            e("hotel", Icons.Rounded.Hotel, "hotel, albergo, alloggio, accommodation, airbnb, booking, ostello, hostel, hospedagem, pousada, b&b"),
            e("luggage", Icons.Rounded.Luggage, "valigia, luggage, bagagli, baggage, mala, bagagem, viaggi, travel, viagem"),
            e("beach", Icons.Rounded.BeachAccess, "spiaggia, beach, mare, sea, ombrellone, lido, praia, vacanze, holiday, ferie, vacation, ferias"),
            e("sun", Icons.Rounded.WbSunny, "estate, summer, sole, sun, crema solare, sunscreen, verao"),
            e("backpack", Icons.Rounded.Backpack, "zaino, backpack, escursioni, trekking, mochila, gita"),
            e("cabin", Icons.Rounded.Cabin, "baita, chalet, campeggio, camping, cabin, rifugio, montagna, mountain"),
            e("landscape", Icons.Rounded.Landscape, "escursione, excursion, panorama, gite, trip, passeio"),
            e("forest", Icons.Rounded.Forest, "bosco, forest, natura, trilha, foresta"),
            e("map", Icons.Rounded.Map, "mappa, map, guida, guide, tour guidato"),
            e("tour", Icons.Rounded.Tour, "tour, visite guidate, guided tour, excursoes"),
            e("sightseeing", Icons.Rounded.LocalSee, "turismo, sightseeing, tourism, attrazioni turistiche, monumenti"),
            e("world", Icons.Rounded.Public, "estero, abroad, internazionale, international, mondo, world, exterior"),
            e("takeoff", Icons.Rounded.FlightTakeoff, "aeroporto, airport, partenza, departure, aeroporto taxa, check in"),
            e("translate", Icons.Rounded.Translate, "lingue, languages, corso di lingua, language course, traduzioni, translation, idiomas"),
            e("passport", Icons.Rounded.Badge, "passaporto, passport, visto, visa, documenti, documents, carta identita, id card, documentos"),
            e("scuba", Icons.Rounded.ScubaDiving, "immersioni, diving, scuba, snorkeling, sub, mergulho"),
        )
        group(
            R.string.icons_money,
            e("money", Icons.Rounded.Payments, "soldi, money, pagamenti, payments, contanti, cash, dinheiro, stipendio, salary, salario"),
            e("cash", Icons.Rounded.AttachMoney, "dollari, dollars, usd, guadagni, earnings, entrate, income, renda"),
            e("euro", Icons.Rounded.Euro, "euro, eur"),
            e("exchange", Icons.Rounded.CurrencyExchange, "cambio, exchange, cambio valuta, currency exchange, wise, revolut, cambio moeda"),
            e("bitcoin", Icons.Rounded.CurrencyBitcoin, "bitcoin, crypto, cripto, criptovalute, cryptocurrency, btc, ethereum"),
            e("savings", Icons.Rounded.Savings, "risparmi, risparmio, savings, salvadanaio, piggy bank, poupanca, fondo emergenza"),
            e("bank", Icons.Rounded.AccountBalance, "banca, bank, tasse, taxes, imposte, impostos, governo, government, commissioni bancarie, banco"),
            e("card", Icons.Rounded.CreditCard, "carta, card, carta di credito, credit card, cartao, rate, installments, parcelas"),
            e("wallet", Icons.Rounded.AccountBalanceWallet, "portafoglio, wallet, carteira, paghetta, pocket money"),
            e("coins", Icons.Rounded.Toll, "monete, coins, spiccioli, change, moedas, mance, tips, gorjeta"),
            e("paid", Icons.Rounded.Paid, "rimborso, reimbursement, pagato, paid, fattura pagata"),
            e("pos", Icons.Rounded.PointOfSale, "pos, cassa, checkout, vendite negozio, maquininha"),
            e("trending", Icons.AutoMirrored.Rounded.TrendingUp, "investimenti, investments, investing, borsa, stocks, azioni, etf, fondi, funds, investimentos, acoes"),
            e("chart", Icons.AutoMirrored.Rounded.ShowChart, "trading, dividendi, dividends, rendimenti, returns, interessi, interest, juros"),
            e("calculate", Icons.Rounded.Calculate, "commercialista, accountant, contabilita, accounting, calcoli, contador, irpf, 730"),
            e("receiptlong", Icons.AutoMirrored.Rounded.ReceiptLong, "fatture, invoices, ricevute, receipts, scontrini, nota fiscal, boleto"),
            e("document", Icons.Rounded.Description, "documenti, documents, pratiche, paperwork, notaio, notary, cartorio, burocrazia, bureaucracy"),
            e("percent", Icons.Rounded.Percent, "commissioni, fees, percentuale, interessi passivi, taxa, tarifa"),
            e("insurance", Icons.Rounded.HealthAndSafety, "assicurazione, insurance, polizza, policy, seguro, assicurazione sanitaria, health insurance, plano de saude"),
            e("shield", Icons.Rounded.Shield, "protezione, protection, garanzia, warranty, sicurezza, security, antivirus, vpn abbonamento"),
            e("realestate", Icons.Rounded.RealEstateAgent, "agenzia immobiliare, real estate, immobili, property, imobiliaria"),
            e("send", Icons.AutoMirrored.Rounded.Send, "trasferimenti, invio soldi, transfer, sent, bonifico, pix, ted, envio"),
            e("received", Icons.AutoMirrored.Rounded.CallReceived, "ricevuti, ricevuto, received, soldi ricevuti, money received, recebido, da altri, from others"),
            e("undo", Icons.AutoMirrored.Rounded.Undo, "rimborsi, refunds, resi, returns, reembolso, estorno, devolucao"),
            e("handshake", Icons.Rounded.Handshake, "prestiti, loans, debiti, debts, crediti, emprestimo, divida, accordo"),
            e("work", Icons.Rounded.Work, "lavoro, work, job, ufficio, office, trabalho, emprego, freelance"),
            e("business", Icons.Rounded.BusinessCenter, "affari, business, azienda, company, partita iva, empresa, negocio"),
            e("gavel", Icons.Rounded.Gavel, "avvocato, lawyer, legale, legal, tribunale, court, multe legali, advogado"),
            e("school", Icons.Rounded.School, "scuola, school, istruzione, education, universita, university, corsi, courses, escola, faculdade, curso"),
            e("science", Icons.Rounded.Science, "scienza, science, laboratorio, lab, ricerca, research"),
            e("engineering", Icons.Rounded.Engineering, "tecnico, technician, operaio, worker, servizi tecnici, consulenza, consulting"),
            e("print", Icons.Rounded.Print, "stampa, print, stampante, printer, copisteria, fotocopie, copies, cancelleria, stationery, papelaria"),
            e("quote", Icons.Rounded.RequestQuote, "preventivo, quote, estimate, orcamento, compenso, fee freelance"),
        )
        group(
            R.string.icons_people,
            e("family", Icons.Rounded.FamilyRestroom, "famiglia, family, familia, parenti, relatives"),
            e("child", Icons.Rounded.ChildCare, "figli, bambini, children, kids, child, babysitter, asilo, nursery, criancas, filhos, creche"),
            e("baby", Icons.Rounded.ChildFriendly, "neonato, baby, pannolini, diapers, bebe, fraldas, passeggino"),
            e("stroller", Icons.Rounded.Stroller, "carrozzina, stroller, prima infanzia"),
            e("group", Icons.Rounded.Group, "amici, friends, gruppo, group, amigos, uscite, outings, condivise, shared"),
            e("person", Icons.Rounded.Person, "personale, personal, io, me, pessoal, spese personali"),
            e("man", Icons.Rounded.Man, "uomo, man, lui, him, homem"),
            e("woman", Icons.Rounded.Woman, "donna, woman, lei, her, mulher"),
            e("heart", Icons.Rounded.Favorite, "amore, love, partner, fidanzata, fidanzato, girlfriend, boyfriend, coppia, couple, appuntamento, date, namorada, namorado"),
            e("pets", Icons.Rounded.Pets, "animali, pets, cane, gatto, dog, cat, veterinario, vet, pet shop, cachorro, gato, petshop"),
            e("volunteer", Icons.Rounded.VolunteerActivism, "donazioni, donations, beneficenza, charity, volontariato, volunteering, doacoes, caridade"),
            e("church", Icons.Rounded.Church, "chiesa, church, religione, religion, offerta, decima, igreja, dizimo"),
            e("diversity", Icons.Rounded.Diversity3, "comunita, community, associazione, association, club sociale"),
        )
        group(
            R.string.icons_tech,
            e("laptop", Icons.Rounded.Laptop, "computer portatile, laptop, notebook, tecnologia, technology, tecnologia"),
            e("computer", Icons.Rounded.Computer, "computer, pc, desktop, monitor, hardware"),
            e("tablet", Icons.Rounded.TabletAndroid, "tablet, ipad"),
            e("devices", Icons.Rounded.Devices, "dispositivi, devices, elettronica, electronics, gadget, eletronicos"),
            e("ai", Icons.Rounded.SmartToy, "ai, ia, intelligenza artificiale, artificial intelligence, chatbot, claude, chatgpt, openai, anthropic, gemini, robot"),
            e("cloud", Icons.Rounded.Cloud, "cloud, archiviazione online, icloud, dropbox, backup online, proton"),
            e("storage", Icons.Rounded.Storage, "server, hosting, dominio, domain, vps"),
            e("memory", Icons.Rounded.Memory, "componenti, components, chip, ram, hardware pc"),
            e("code", Icons.Rounded.Code, "software, programmazione, programming, sviluppo, developer, licenze software, app, apps a pagamento, github"),
            e("apps", Icons.Rounded.Apps, "app, apps, applicazioni, applications, app store, play store, aplicativos"),
            e("simcard", Icons.Rounded.SimCard, "sim card, esim, roaming, dati mobili, mobile data, chip celular"),
            e("keyboard", Icons.Rounded.Keyboard, "tastiera, keyboard, periferiche, peripherals, teclado"),
            e("mouse", Icons.Rounded.Mouse, "mouse"),
            e("battery", Icons.Rounded.BatteryChargingFull, "batteria, battery, caricatore, charger, powerbank, carregador"),
            e("cable", Icons.Rounded.Cable, "cavi, cavo, cables, cable, adattatori, adapters, cabos"),
            e("vpn", Icons.Rounded.VpnKey, "vpn, password manager, sicurezza online, licenza, license key"),
            e("email", Icons.Rounded.Email, "email, posta elettronica, newsletter, mail service"),
        )
        group(
            R.string.icons_other,
            e("category", Icons.Rounded.Category, "categoria, category, generale, general, varie"),
            e("more", Icons.Rounded.MoreHoriz, "altro, altre, other, others, misc, varie, outros, diversos"),
            e("star", Icons.Rounded.Star, "preferiti, favorites, speciale, special, extra, lusso, luxury"),
            e("label", Icons.AutoMirrored.Rounded.Label, "etichetta, label, tag, varie"),
            e("bookmark", Icons.Rounded.Bookmark, "segnalibro, bookmark, salvati, saved"),
            e("pin", Icons.Rounded.PushPin, "fisso, fixed, fisse, spese fisse, fixed costs, importante, important"),
            e("flag", Icons.Rounded.Flag, "obiettivi, goals, traguardo, meta, metas"),
            e("event", Icons.Rounded.Event, "eventi annuali, calendario, calendar, appuntamenti, appointments, prenotazioni, bookings, agenda"),
            e("schedule", Icons.Rounded.Schedule, "orario, ore, hours, time, tempo, ritardi"),
            e("renew", Icons.Rounded.Autorenew, "rinnovi, renewals, ricorrenti, recurring, rinnovo, mensile, monthly, renovacao"),
            e("eco", Icons.Rounded.Eco, "eco, bio, biologico, organic, vegan, vegano, ambiente, environment, sostenibile"),
            e("recycling", Icons.Rounded.Recycling, "riciclo, recycling, usato, second hand, vinted, ebay, brecho, olx, mercado livre"),
            e("mail", Icons.Rounded.LocalPostOffice, "posta, post, poste, francobolli, stamps, lettere, letters, correio, raccomandata"),
            e("lock", Icons.Rounded.Lock, "privato, private, segreto, secret, cassaforte, safe"),
            e("warning", Icons.Rounded.Warning, "imprevisti, unexpected, emergenze, multe, danni, damages, imprevistos"),
        )
    }

    val groups: List<Group> get() = groupList

    val all: Map<String, ImageVector> = LinkedHashMap<String, ImageVector>().apply { items.forEach { put(it.key, it.vector) } }

    fun get(name: String?): ImageVector = all[name] ?: Icons.Rounded.Category

    /** Lower case, no accents, single spaces ("Caffè" → "caffe"). */
    private fun norm(s: String): String =
        Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD).replace(accents, "").replace(others, " ").trim()

    private val accents = Regex("\\p{Mn}+")
    private val others = Regex("[^a-z0-9&]+")

    private fun score(item: Item, q: String, words: List<String>): Int {
        var best = 0
        item.words.forEachIndexed { i, k ->
            val s = when {
                k == q -> 10
                k.contains(' ') -> when {
                    q.contains(k) -> 8
                    q.length >= 3 && k.startsWith(q) -> 5
                    else -> 0
                }
                words.any { it == k } -> 8
                words.any { it.length >= 3 && k.startsWith(it) } -> 5 // still typing: "tax" → taxi
                words.any { k.length >= 4 && it.startsWith(k) } -> 4 // a longer word: "bollette" → "bolletta"? no; "taxis" → "taxi"
                words.any { it.length >= 5 && k.length >= 5 && it.take(5) == k.take(5) } -> 3 // "bollette" ~ "bolletta"
                else -> 0
            }
            // The first word is the icon's main meaning: it wins a tie.
            val withBonus = if (s > 0 && i == 0) s + 1 else s
            if (withBonus > best) best = withBonus
        }
        return best
    }

    /** The icons that fit [name] best, best first (empty if nothing fits). */
    fun suggest(name: String, limit: Int = 6): List<String> {
        val q = norm(name)
        if (q.length < 2) return emptyList()
        val words = q.split(' ').filter { it.isNotEmpty() }
        return items.asSequence()
            .map { it to score(it, q, words) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenBy { it.first.order })
            .take(limit).map { it.first.key }.toList()
    }

    /** The icon menu's search: every icon whose words match what's typed. */
    fun search(text: String): List<String> = suggest(text, limit = Int.MAX_VALUE)
}
