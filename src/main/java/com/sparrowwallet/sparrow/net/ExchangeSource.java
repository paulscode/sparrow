package com.sparrowwallet.sparrow.net;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.google.gson.annotations.SerializedName;
import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.event.ExchangeRatesUpdatedEvent;
import javafx.concurrent.ScheduledService;
import javafx.concurrent.Service;
import javafx.concurrent.Task;
import org.girod.javafx.svgimage.SVGImage;
import org.girod.javafx.svgimage.SVGLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Where the fiat estimate beside a coin amount comes from.
 *
 * <p>Upstream Sparrow offers Coinbase, Coingecko and mempool.space, all of which price BTC on the
 * SHA256 chain. This wallet holds BTCB2, so every one of those quotes the wrong asset: with BTC near
 * $79,800 and BTCB2 near $700, they overstate a balance by roughly 114 times. A wrong number carries
 * further than a missing one, so they are gone rather than merely not the default. What is left is
 * the chain's own market, and None.
 *
 * <p>The chain's market was the Neoxa exchange until it was breached and closed in November 2026; it is
 * now NonKYC. Settings saved while it was Neoxa name {@code NEOXA}, which reads as {@link #NONKYC}.
 */
public enum ExchangeSource {
    NONE("None", null) {
        @Override
        public List<Currency> getSupportedCurrencies() {
            return Collections.emptyList();
        }

        @Override
        public Double getExchangeRate(Currency currency) {
            return null;
        }

        @Override
        public Map<Date, Double> getHistoricalExchangeRates(Currency currency, Date start, Date end) {
            return Collections.emptyMap();
        }
    },
    @SerializedName(value = "NONKYC", alternate = {"NEOXA"})
    NONKYC("NonKYC", "No historical rates") {
        @Override
        public List<Currency> getSupportedCurrencies() {
            //Every fiat Coingecko lists, because the dollar price is carried into the others by the
            //conversion in usdToCurrency. Coingecko is not selectable as a source any more; it is
            //used here only to turn dollars into another currency.
            return withUsd(fiatCurrencies(getCoinGeckoRates()));
        }

        @Override
        public Double getExchangeRate(Currency currency) {
            Double btcb2Usd = getBtcb2Usd();
            if(btcb2Usd == null) {
                return null;
            }

            if(USD.equalsIgnoreCase(currency.getCurrencyCode())) {
                return btcb2Usd;
            }

            CoinGeckoRates rates = getCoinGeckoRates();
            return usdToCurrency(btcb2Usd, getRate(rates, USD), getRate(rates, currency.getCurrencyCode()));
        }

        /**
         * BTCB2 in dollars: NonKYC's XBT_USDT market, or CoinCodex's price while NonKYC can't be
         * read or has paused that market.
         *
         * <p>XBT_USDT is used rather than XBT_BTC multiplied by an outside BTC price, which is
         * the obvious construction and is wrong here: a thin BTC market drifts from the wider one,
         * and multiplying by an outside BTC price counts that gap twice. USDT is treated as a dollar,
         * an approximation well inside the error that matters for an estimate on an asset this
         * volatile.
         */
        private Double getBtcb2Usd() {
            Double price = requestPrice(NONKYC_URL, NonKYCMarket.class);
            if(price == null) {
                price = requestPrice(COINCODEX_URL, CoinCodexCoin.class);
            }

            return price;
        }

        private <T> Double requestPrice(String url, Class<T> type) {
            if(log.isInfoEnabled()) {
                log.info("Requesting exchange rates from " + url);
            }

            HttpClientService httpClientService = AppServices.getHttpClientService();
            try {
                T reply = httpClientService.requestJson(url, type, HTTP_HEADERS);
                Double price = reply instanceof NonKYCMarket market ? btcb2Price(market) : coinCodexPrice((CoinCodexCoin)reply);
                if(price == null) {
                    log.warn("No usable BTCB2 price at " + url);
                }

                return price;
            } catch(Exception e) {
                if(log.isDebugEnabled()) {
                    log.warn("Error retrieving currency rates", e);
                } else {
                    log.warn("Error retrieving currency rates (" + e.getMessage() + ")");
                }
                return null;
            }
        }

        private CoinGeckoRates getCoinGeckoRates() {
            String url = "https://api.coingecko.com/api/v3/exchange_rates";

            if(log.isInfoEnabled()) {
                log.info("Requesting currency conversions from " + url);
            }

            HttpClientService httpClientService = AppServices.getHttpClientService();
            try {
                return httpClientService.requestJson(url, CoinGeckoRates.class, HTTP_HEADERS);
            } catch(Exception e) {
                if(log.isDebugEnabled()) {
                    log.warn("Error retrieving currency conversions", e);
                } else {
                    log.warn("Error retrieving currency conversions (" + e.getMessage() + ")");
                }
                return new CoinGeckoRates();
            }
        }

        @Override
        public Map<Date, Double> getHistoricalExchangeRates(Currency currency, Date start, Date end) {
            //Not charted: BTCB2's history is short, and its market changed venue when Neoxa closed.
            return Collections.emptyMap();
        }
    };

    private static final Logger log = LoggerFactory.getLogger(ExchangeSource.class);
    private static final Map<String, String> HTTP_HEADERS = Map.of("User-Agent", "Mozilla/4.0 (compatible; MSIE 9.0; Windows NT 6.1)", "Accept", "*/*");

    private static final String USD = "USD";

    /**
     * The market the dollar price is read from, and what stands in for it.
     *
     * <p>NonKYC renamed BTCB2's ticker to XBT on 2026-12-01, keeping the same markets. The old
     * BTCB2 symbols are not tried as well: a freed symbol can be given to another coin. For the same
     * reason the answer has to name the coin, not just the market. CoinCodex lists BTCB2 as BTCB21
     * (shown as XBT); its own "BTCB2" is another coin, so the answer's slug is checked too.
     */
    static final String NONKYC_URL = "https://api.nonkyc.io/api/v2/market/getbysymbol/XBT_USDT";
    static final String NONKYC_SYMBOL = "XBT/USDT";
    static final String NONKYC_COIN_NAME = "Bitcoin Blake2B";
    static final String COINCODEX_URL = "https://coincodex.com/api/coincodex/get_coin/BTCB21";
    static final String COINCODEX_SLUG = "bitcoin-blake2b";

    private final String name;
    private final String description;

    ExchangeSource(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public abstract List<Currency> getSupportedCurrencies();

    public abstract Double getExchangeRate(Currency currency);

    public abstract Map<Date, Double> getHistoricalExchangeRates(Currency currency, Date start, Date end);

    /**
     * BTCB2 in dollars out of NonKYC's market, or null unless it is this market, for this coin, and
     * it is trading.
     */
    static Double btcb2Price(NonKYCMarket market) {
        if(market == null || !NONKYC_SYMBOL.equals(market.symbol) || !NONKYC_COIN_NAME.equalsIgnoreCase(market.primaryName)
                || !Boolean.TRUE.equals(market.isActive) || Boolean.TRUE.equals(market.isPaused)) {
            return null;
        }

        try {
            return market.lastPrice == null ? null : validPrice(Double.parseDouble(market.lastPrice));
        } catch(NumberFormatException e) {
            return null;
        }
    }

    /**
     * BTCB2 in dollars out of CoinCodex's answer, or null unless it is for this coin.
     */
    static Double coinCodexPrice(CoinCodexCoin coin) {
        if(coin == null || !COINCODEX_SLUG.equals(coin.slug)) {
            return null;
        }

        return validPrice(coin.last_price_usd);
    }

    /**
     * What Coingecko says one bitcoin is worth in a currency, used only as one half of a ratio.
     */
    static Double getRate(CoinGeckoRates rates, String currencyCode) {
        if(rates == null || currencyCode == null) {
            return null;
        }

        return rates.rates.entrySet().stream()
                .filter(rate -> rate.getValue() != null && currencyCode.equalsIgnoreCase(rate.getKey()))
                .map(rate -> rate.getValue().value)
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
    }

    /**
     * The fiat currencies in a parsed rate table, which is what the picker offers alongside dollars.
     */
    static List<Currency> fiatCurrencies(CoinGeckoRates rates) {
        if(rates == null) {
            return List.of();
        }

        return rates.rates.entrySet().stream()
                .filter(rate -> rate.getValue() != null && "fiat".equals(rate.getValue().type)
                        && isValidISO4217Code(rate.getKey().toUpperCase(Locale.ROOT)))
                .map(rate -> Currency.getInstance(rate.getKey().toUpperCase(Locale.ROOT)))
                .collect(Collectors.toList());
    }

    /**
     * The convertible currencies, with dollars guaranteed to be among them and first.
     *
     * <p>Dollars are the currency BTCB2 actually trades in, and quoting it needs nothing but NonKYC.
     * Everything else is reached by borrowing a conversion from Coingecko, so a Coingecko outage
     * empties that list. Without this, such an outage would also take away the one currency that
     * was still working, and leave the picker disabled on a wallet whose rate was fine.
     *
     * <p>First, not merely present, because the picker falls back to the head of the list when it
     * has nothing configured to select.
     */
    static List<Currency> withUsd(List<Currency> converted) {
        List<Currency> currencies = new ArrayList<>();
        currencies.add(Currency.getInstance(USD));
        for(Currency currency : converted) {
            if(!currencies.contains(currency)) {
                currencies.add(currency);
            }
        }

        return currencies;
    }

    /**
     * A traded price, or null for one that is not.
     *
     * <p>A pair that has never traded reports zero, and a zero shown as a price does not read as
     * "unknown", it reads as "your coins are worth nothing". Absent is the honest rendering, and it
     * is what every other failure here produces.
     */
    static Double validPrice(Double lastPrice) {
        if(lastPrice == null || lastPrice <= 0.0d || !Double.isFinite(lastPrice)) {
            return null;
        }

        return lastPrice;
    }

    /**
     * A dollar price of BTCB2 restated in another currency.
     *
     * <p>The two arguments after the price are Coingecko's quotes for BTC in dollars and BTC in the
     * target currency. Dividing one by the other leaves the currency conversion and cancels BTC
     * out completely, so Coingecko's opinion of what bitcoin is worth cannot reach the result. That
     * is the point of doing it this way: only the ratio between two of its fiat quotes is used, and
     * a BTC price that is stale, wrong, or from a different chain entirely changes nothing.
     *
     * <p>Null if any input is missing or unusable, because a dollar figure wearing another
     * currency's symbol is worse than no figure.
     */
    static Double usdToCurrency(Double btcb2Usd, Double btcPerUsd, Double btcPerCurrency) {
        if(btcb2Usd == null || btcPerUsd == null || btcPerCurrency == null) {
            return null;
        }
        if(btcPerUsd <= 0.0d || btcPerCurrency <= 0.0d || !Double.isFinite(btcPerUsd) || !Double.isFinite(btcPerCurrency)) {
            return null;
        }

        return btcb2Usd * (btcPerCurrency / btcPerUsd);
    }

    private static boolean isValidISO4217Code(String code) {
        try {
            Currency currency = Currency.getInstance(code);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    @Override
    public String toString() {
        return name;
    }

    public SVGImage getSVGImage() {
        try {
            URL url = AppServices.class.getResource("/image/exchangesource/" + name.toLowerCase(Locale.ROOT) + "-icon.svg");
            if(url != null) {
                return SVGLoader.load(url);
            }
        } catch(Exception e) {
            log.error("Could not load exchange source image for " + name);
        }

        return null;
    }

    public static class CurrenciesService extends Service<List<Currency>> {
        private final ExchangeSource exchangeSource;

        public CurrenciesService(ExchangeSource exchangeSource) {
            this.exchangeSource = exchangeSource;
        }

        @Override
        protected Task<List<Currency>> createTask() {
            return new Task<>() {
                protected List<Currency> call() {
                    return exchangeSource.getSupportedCurrencies();
                }
            };
        }
    }

    public static class RatesService extends ScheduledService<ExchangeRatesUpdatedEvent> {
        private final ExchangeSource exchangeSource;
        private final Currency selectedCurrency;

        public RatesService(ExchangeSource exchangeSource, Currency selectedCurrency) {
            this.exchangeSource = exchangeSource;
            this.selectedCurrency = selectedCurrency;
        }

        protected Task<ExchangeRatesUpdatedEvent> createTask() {
            return new Task<>() {
                protected ExchangeRatesUpdatedEvent call() {
                    Double rate = exchangeSource.getExchangeRate(selectedCurrency);
                    return new ExchangeRatesUpdatedEvent(selectedCurrency, rate);
                }
            };
        }

        public ExchangeSource getExchangeSource() {
            return exchangeSource;
        }
    }

    static class CoinGeckoRates {
        public Map<String, CoinGeckoRate> rates = new LinkedHashMap<>();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class CoinGeckoRate {
        public String name;
        public String unit;
        public Double value;
        public String type;
    }

    //Annotated because these feeds carry many fields we do not read and add more over time, and an
    //unknown key must not be able to take the fiat estimate down with it. NonKYC sends its numbers
    //as strings.
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class NonKYCMarket {
        public String symbol;
        public String primaryName;
        public String lastPrice;
        public Boolean isActive;
        public Boolean isPaused;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class CoinCodexCoin {
        public String slug;
        public Double last_price_usd;
    }
}
