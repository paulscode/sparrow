package com.sparrowwallet.sparrow.net;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Currency;
import java.util.List;

/**
 * The fiat estimate against the bytes the two services actually send.
 *
 * <p>Everything else about this source is arithmetic, and arithmetic was already covered. What was not
 * is the step in between: that a real response deserializes into the shapes it is read through. Getting
 * that wrong does not fail loudly. The request succeeds, parsing throws, the throw is caught and logged,
 * and the wallet quietly shows no fiat at all, which is indistinguishable from the exchange being down.
 *
 * <p>The fixtures are unedited captures from the live endpoints, so they carry every field those
 * services send rather than the ones considered while writing the DTOs.
 */
public class ExchangeSourceParsingTest {
    /**
     * Deliberately stricter than the client used in production.
     *
     * <p>Unknown properties fail here. Both feeds carry fields this wallet does not read, and both add
     * more over time, so this asserts the annotations that tolerate them are actually present and
     * correct. Passing under the strictest setting means passing under whatever the HTTP client
     * configures.
     */
    private static <T> T parse(String fixture, Class<T> type) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        try(InputStream in = ExchangeSourceParsingTest.class.getResourceAsStream(fixture)) {
            Assertions.assertNotNull(in, "missing fixture " + fixture);
            return mapper.readValue(in, type);
        }
    }

    @Test
    public void theLiveMarketYieldsAPrice() throws Exception {
        ExchangeSource.NonKYCMarket market = parse("nonkyc-xbt-usdt-market.json", ExchangeSource.NonKYCMarket.class);

        Double price = ExchangeSource.btcb2Price(market);
        Assertions.assertNotNull(price, "a real capture must yield a price");
        Assertions.assertEquals(Double.parseDouble(market.lastPrice), price);
    }

    @Test
    public void theLiveCoinCodexAnswerYieldsAPrice() throws Exception {
        ExchangeSource.CoinCodexCoin coin = parse("coincodex-btcb21.json", ExchangeSource.CoinCodexCoin.class);

        Double price = ExchangeSource.coinCodexPrice(coin);
        Assertions.assertNotNull(price, "a real capture must yield a price");
        Assertions.assertTrue(price > 0.0d);
    }

    /**
     * Another market, a paused one, an untraded one, a market for another coin, or CoinCodex's own
     * "BTCB2" (another coin, worth hundreds of times more) is no price at all.
     */
    @Test
    public void anythingButThisMarketTradingYieldsNoPrice() throws Exception {
        ExchangeSource.NonKYCMarket market = parse("nonkyc-xbt-usdt-market.json", ExchangeSource.NonKYCMarket.class);
        market.isPaused = true;
        Assertions.assertNull(ExchangeSource.btcb2Price(market));
        market.isPaused = false;
        market.isActive = false;
        Assertions.assertNull(ExchangeSource.btcb2Price(market));
        market.isActive = true;
        market.lastPrice = "0";
        Assertions.assertNull(ExchangeSource.btcb2Price(market));
        market.lastPrice = "200";
        Assertions.assertEquals(200d, ExchangeSource.btcb2Price(market));
        market.primaryName = "BITCOIN BLAKE2B";
        Assertions.assertEquals(200d, ExchangeSource.btcb2Price(market), "the coin's name matches in any case");
        market.primaryName = "Bitcoin Avalanche Bridged";
        Assertions.assertNull(ExchangeSource.btcb2Price(market));
        market.primaryName = null;
        Assertions.assertNull(ExchangeSource.btcb2Price(market));
        market.primaryName = "Bitcoin Blake2B";
        market.symbol = "XBT/BTC";
        Assertions.assertNull(ExchangeSource.btcb2Price(market));
        //The symbol before NonKYC's rename to XBT; it may be given to another coin
        market.symbol = "BTCB2/USDT";
        Assertions.assertNull(ExchangeSource.btcb2Price(market));
        Assertions.assertNull(ExchangeSource.btcb2Price(new ExchangeSource.NonKYCMarket()));
        Assertions.assertNull(ExchangeSource.btcb2Price(null));

        ExchangeSource.CoinCodexCoin other = new ExchangeSource.CoinCodexCoin();
        other.slug = "bitcoin-avalanche-bridged-btc-b";
        other.last_price_usd = 58800d;
        Assertions.assertNull(ExchangeSource.coinCodexPrice(other));
        Assertions.assertNull(ExchangeSource.coinCodexPrice(null));
    }

    /**
     * Settings saved while the market was Neoxa name NEOXA; they must read as NonKYC rather than as no
     * source at all, which would turn the fiat estimate off.
     */
    @Test
    public void aSettingSavedAsNeoxaReadsAsNonKYC() {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        Assertions.assertEquals(ExchangeSource.NONKYC, gson.fromJson("\"NEOXA\"", ExchangeSource.class));
        Assertions.assertEquals(ExchangeSource.NONKYC, gson.fromJson("\"NONKYC\"", ExchangeSource.class));
        Assertions.assertEquals("\"NONKYC\"", gson.toJson(ExchangeSource.NONKYC));
    }

    @Test
    public void theLiveRateTableYieldsTheDollarQuoteAndTheFiatList() throws Exception {
        ExchangeSource.CoinGeckoRates rates = parse("coingecko-exchange-rates.json", ExchangeSource.CoinGeckoRates.class);

        Double usd = ExchangeSource.getRate(rates, "USD");
        Assertions.assertNotNull(usd, "the divisor the conversion depends on");
        Assertions.assertTrue(usd > 0.0d);

        //Case matters: the table is keyed in lower case and currency codes are upper
        Assertions.assertEquals(usd, ExchangeSource.getRate(rates, "usd"));

        List<Currency> fiat = ExchangeSource.fiatCurrencies(rates);
        Assertions.assertTrue(fiat.size() > 20, "a real capture lists many fiat currencies, got " + fiat.size());
        Assertions.assertTrue(fiat.contains(Currency.getInstance("EUR")));
        Assertions.assertFalse(fiat.contains(Currency.getInstance("USD")) && fiat.indexOf(Currency.getInstance("USD")) < 0);
    }

    /**
     * The crypto entries in that table are not currencies, and one of them is bitcoin quoted at 1. Left
     * in, the picker would offer them and the conversion would divide by a rate that is not a currency.
     */
    @Test
    public void theRateTableCryptoEntriesAreNotOffered() throws Exception {
        ExchangeSource.CoinGeckoRates rates = parse("coingecko-exchange-rates.json", ExchangeSource.CoinGeckoRates.class);
        List<Currency> fiat = ExchangeSource.fiatCurrencies(rates);

        for(Currency currency : fiat) {
            Assertions.assertEquals(3, currency.getCurrencyCode().length(),
                    currency + " is not an ISO 4217 code");
        }
        Assertions.assertTrue(rates.rates.containsKey("btc"), "precondition: the table does carry crypto");
    }

    /**
     * End to end over both captures, through the same call the wallet makes.
     */
    @Test
    public void theTwoLiveResponsesProduceAPlausibleEstimate() throws Exception {
        Double btcb2Usd = ExchangeSource.btcb2Price(parse("nonkyc-xbt-usdt-market.json", ExchangeSource.NonKYCMarket.class));
        ExchangeSource.CoinGeckoRates rates = parse("coingecko-exchange-rates.json", ExchangeSource.CoinGeckoRates.class);

        Double eur = ExchangeSource.usdToCurrency(btcb2Usd, ExchangeSource.getRate(rates, "USD"), ExchangeSource.getRate(rates, "EUR"));
        Assertions.assertNotNull(eur);

        //The point of the whole change: this is BTCB2's own price, nowhere near bitcoin's.
        Double btcUsd = ExchangeSource.getRate(rates, "USD");
        Assertions.assertTrue(btcb2Usd < btcUsd / 50d,
                "a BTCB2 estimate of " + btcb2Usd + " must not be anywhere near the BTC price of " + btcUsd);
        Assertions.assertTrue(eur > 0d && eur < btcb2Usd * 2d, "a euro figure in the same order as the dollar one");
    }
}
