package com.harf29.commerce.salesfeed;

import com.harf29.commerce.brand.BrandProperties;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class GoogleMerchantFeedBuilderTests {
    private static final GoogleMerchantFeedBuilder.Config CONFIG = new GoogleMerchantFeedBuilder.Config(
        "https://magaza.example", BrandProperties.DEFAULT_BRAND_NAME, 100, new BigDecimal("79.90"), new BigDecimal("1500.00"));

    private static FeedRow row(String sku, String price) {
        return new FeedRow("kupa-seti", "Kupa Seti", "<p>Güzel &amp; sağlam</p>", "Marka", sku, "4006381333931",
            price == null ? null : new BigDecimal(price), "TRY", new BigDecimal("5.000"), "ADET",
            List.of(), List.of(), List.of(), List.of("https://cdn.example/a.jpg"), "Mutfak > Bardak");
    }

    private static FeedRow with(FeedRow r, java.util.function.UnaryOperator<Builder> change) {
        return change.apply(new Builder(r)).build();
    }

    private static final class Builder {
        String slug, name, desc, brand, sku, barcode, currency, unit, category;
        BigDecimal price, stock;
        List<String> codes, labels, skuImages, productImages;
        Builder(FeedRow r) {
            slug = r.productSlug(); name = r.productName(); desc = r.description(); brand = r.brand(); sku = r.skuCode();
            barcode = r.barcode(); price = r.publicPrice(); currency = r.currency(); stock = r.stockQuantity(); unit = r.saleUnit();
            codes = r.optionCodes(); labels = r.optionLabels(); skuImages = r.skuImages(); productImages = r.productImages();
            category = r.categoryPath();
        }
        FeedRow build() {
            return new FeedRow(slug, name, desc, brand, sku, barcode, price, currency, stock, unit, codes, labels,
                skuImages, productImages, category);
        }
    }

    private static Document parse(FeedResult result) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(result.xml()));
    }

    private static String text(Element item, String name) {
        NodeList nodes = item.getElementsByTagNameNS(GoogleMerchantFeedBuilder.NS, name);
        return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent();
    }

    private static List<Element> items(Document doc) {
        NodeList nodes = doc.getElementsByTagName("item");
        List<Element> list = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) list.add((Element) nodes.item(i));
        return list;
    }

    @Test
    void mapsPublicFieldsAndFormatsPriceWithPeriodAndCurrency() throws Exception {
        FeedResult result = GoogleMerchantFeedBuilder.build(List.of(row("KS-1", "1234.5")), CONFIG, Instant.EPOCH);
        Element item = items(parse(result)).getFirst();
        assertThat(text(item, "id")).isEqualTo("KS-1");
        assertThat(text(item, "price")).isEqualTo("1234.50 TRY");
        assertThat(text(item, "availability")).isEqualTo("in_stock");
        assertThat(text(item, "condition")).isEqualTo("new");
        assertThat(text(item, "brand")).isEqualTo("Marka");
        assertThat(text(item, "gtin")).isEqualTo("4006381333931");
        assertThat(text(item, "identifier_exists")).isNull();
        assertThat(text(item, "image_link")).isEqualTo("https://cdn.example/a.jpg");
        assertThat(text(item, "item_group_id")).isEqualTo("kupa-seti");
        assertThat(text(item, "product_type")).isEqualTo("Mutfak > Bardak");
        assertThat(item.getElementsByTagName("link").item(0).getTextContent()).isEqualTo("https://magaza.example/urun/kupa-seti");
        assertThat(item.getElementsByTagName("description").item(0).getTextContent()).isEqualTo("Güzel &amp; sağlam");
        // price >= free-shipping threshold => 0.00
        assertThat(text(item, "shipping")).contains("TR").contains("79.90 TRY");
    }

    @Test
    void priceRoundsHalfUpToKurusAndRejectsZero() {
        assertThat(GoogleMerchantFeedBuilder.formatPrice(new BigDecimal("10.005"))).isEqualTo("10.01 TRY");
        assertThat(GoogleMerchantFeedBuilder.formatPrice(new BigDecimal("10"))).isEqualTo("10.00 TRY");
        assertThat(GoogleMerchantFeedBuilder.formatPrice(new BigDecimal("0.001"))).isNull();
        assertThat(GoogleMerchantFeedBuilder.formatPrice(BigDecimal.ZERO)).isNull();
        assertThat(GoogleMerchantFeedBuilder.formatPrice(null)).isNull();
    }

    @Test
    void freeShippingAtOrAboveThreshold() throws Exception {
        FeedRow expensive = with(row("KS-2", "1500.00"), b -> b);
        Element item = items(parse(GoogleMerchantFeedBuilder.build(List.of(expensive), CONFIG, Instant.EPOCH))).getFirst();
        assertThat(item.getElementsByTagNameNS(GoogleMerchantFeedBuilder.NS, "shipping").item(0).getTextContent()).contains("0.00 TRY");
    }

    @Test
    void outOfStockStaysInFeedAsOutOfStock() throws Exception {
        FeedRow r = with(row("KS-3", "10"), b -> { b.stock = new BigDecimal("0.500"); return b; });
        Element item = items(parse(GoogleMerchantFeedBuilder.build(List.of(r), CONFIG, Instant.EPOCH))).getFirst();
        assertThat(text(item, "availability")).isEqualTo("out_of_stock");
    }

    @Test
    void gtinOnlyWhenCheckDigitIsValid() throws Exception {
        assertThat(Gtin.normalize("4006381333931")).isEqualTo("4006381333931");
        assertThat(Gtin.normalize("036000291452")).isEqualTo("036000291452");
        assertThat(Gtin.normalize("96385074")).isEqualTo("96385074");
        assertThat(Gtin.normalize("4006381333932")).isNull();
        assertThat(Gtin.normalize("ABC123")).isNull();
        assertThat(Gtin.normalize("000000000000")).isNull();
        assertThat(Gtin.normalize("IC-12345")).isNull();
        assertThat(Gtin.normalize(null)).isNull();

        FeedRow bad = with(row("KS-4", "10"), b -> { b.barcode = "4006381333932"; return b; });
        FeedRow none = with(row("KS-5", "10"), b -> { b.barcode = null; return b; });
        FeedResult result = GoogleMerchantFeedBuilder.build(List.of(bad, none), CONFIG, Instant.EPOCH);
        for (Element item : items(parse(result))) {
            assertThat(text(item, "gtin")).isNull();
            assertThat(text(item, "identifier_exists")).isEqualTo("no");
        }
        assertThat(result.warnings()).containsEntry("INVALID_GTIN", 1).containsEntry("MISSING_GTIN", 1);
        assertThat(result.itemCount()).isEqualTo(2);
    }

    @Test
    void exclusionRulesCountReasons() {
        List<FeedRow> rows = List.of(
            row("OK-1", "10"),
            row("NOPRICE", null),
            row("ZERO", "0"),
            with(row("NOIMG", "10"), b -> { b.productImages = List.of(); return b; }),
            with(row("RELIMG-BAD", "10"), b -> { b.productImages = List.of("javascript:alert(1)", "foo.jpg"); return b; }),
            with(row("NOBRAND", "10"), b -> { b.brand = "  "; return b; }),
            with(row("NODESC", "10"), b -> { b.desc = "<p> </p>"; return b; }),
            with(row("KG", "10"), b -> { b.unit = "KG"; return b; }),
            with(row("A".repeat(51), "10"), b -> b));
        FeedResult result = GoogleMerchantFeedBuilder.build(rows, CONFIG, Instant.EPOCH);
        assertThat(result.itemCount()).isEqualTo(1);
        assertThat(result.excluded())
            .containsEntry("MISSING_PRICE", 2).containsEntry("MISSING_IMAGE", 2).containsEntry("MISSING_BRAND", 1)
            .containsEntry("MISSING_DESCRIPTION", 1).containsEntry("UNSUPPORTED_SALE_UNIT", 1).containsEntry("ID_TOO_LONG", 1);
        assertThat(result.excludedCount()).isEqualTo(8);
        assertThat(result.totalCandidates()).isEqualTo(9);
    }

    @Test
    void relativeImagePathsResolveAgainstBaseUrlAndSkuImagesWin() throws Exception {
        FeedRow r = with(row("KS-6", "10"), b -> {
            b.skuImages = List.of("/api/v1/catalog/media/9", "https://cdn.example/b.jpg");
            return b;
        });
        Element item = items(parse(GoogleMerchantFeedBuilder.build(List.of(r), CONFIG, Instant.EPOCH))).getFirst();
        assertThat(text(item, "image_link")).isEqualTo("https://magaza.example/api/v1/catalog/media/9");
        assertThat(text(item, "additional_image_link")).isEqualTo("https://cdn.example/b.jpg");
    }

    @Test
    void variantsShareGroupIdAndGetOptionAttributesAndTitleSuffix() throws Exception {
        FeedRow red = with(row("KS-R", "10"), b -> { b.codes = List.of("renk", "beden"); b.labels = List.of("Kırmızı", "L"); return b; });
        FeedRow blue = with(row("KS-B", "12"), b -> { b.codes = List.of("renk", "beden"); b.labels = List.of("Mavi", "L"); return b; });
        List<Element> items = items(parse(GoogleMerchantFeedBuilder.build(List.of(red, blue), CONFIG, Instant.EPOCH)));
        assertThat(items).hasSize(2);
        assertThat(text(items.get(0), "item_group_id")).isEqualTo(text(items.get(1), "item_group_id")).isEqualTo("kupa-seti");
        assertThat(text(items.get(0), "id")).isNotEqualTo(text(items.get(1), "id"));
        assertThat(text(items.get(0), "color")).isEqualTo("Kırmızı");
        assertThat(text(items.get(1), "size")).isEqualTo("L");
        assertThat(items.get(0).getElementsByTagName("title").item(0).getTextContent()).isEqualTo("Kupa Seti - Kırmızı - L");
    }

    @Test
    void longSlugGroupIdIsShortenedDeterministically() {
        String slug = "x".repeat(120);
        String id = GoogleMerchantFeedBuilder.groupId(slug);
        assertThat(id).hasSize(50).isEqualTo(GoogleMerchantFeedBuilder.groupId(slug));
        assertThat(GoogleMerchantFeedBuilder.groupId(slug + "y")).isNotEqualTo(id);
    }

    @Test
    void escapesMarkupAndDropsIllegalXmlCharactersAndStaysWellFormed() throws Exception {
        String nasty = "A&B <script>\"x\" 'y' \u0000\u0001\u000B ok 😀 İğüşöç ￾";
        FeedRow r = with(row("KS-7", "10"), b -> { b.name = nasty; b.brand = "Ben & Ben <b>"; b.category = "A > B & C"; return b; });
        FeedResult result = GoogleMerchantFeedBuilder.build(List.of(r), CONFIG, Instant.EPOCH);
        String xml = new String(result.xml(), StandardCharsets.UTF_8);
        assertThat(xml).contains("A&amp;B &lt;script&gt;&quot;x&quot; &apos;y&apos;").doesNotContain("<script>").doesNotContain("\u0000");
        Element item = items(parse(result)).getFirst();
        assertThat(item.getElementsByTagName("title").item(0).getTextContent())
            .isEqualTo("A&B <script>\"x\" 'y' ok 😀 İğüşöç");
        assertThat(text(item, "brand")).isEqualTo("Ben & Ben <b>");
    }

    @Test
    void truncatesLongTitleAndDescriptionOnCodePoints() throws Exception {
        FeedRow r = with(row("KS-8", "10"), b -> { b.name = "😀".repeat(200); b.desc = "d".repeat(6000); return b; });
        Element item = items(parse(GoogleMerchantFeedBuilder.build(List.of(r), CONFIG, Instant.EPOCH))).getFirst();
        String title = item.getElementsByTagName("title").item(0).getTextContent();
        assertThat(title.codePointCount(0, title.length())).isEqualTo(150);
        assertThat(item.getElementsByTagName("description").item(0).getTextContent()).hasSize(5000);
    }

    @Test
    void maxItemsCapsOutputAndReportsTruncation() throws Exception {
        GoogleMerchantFeedBuilder.Config small = new GoogleMerchantFeedBuilder.Config(
            "https://magaza.example", BrandProperties.DEFAULT_BRAND_NAME, 2, new BigDecimal("79.90"), new BigDecimal("1500.00"));
        FeedResult result = GoogleMerchantFeedBuilder.build(
            List.of(row("A1", "1"), row("A2", "1"), row("A3", "1")), small, Instant.EPOCH);
        assertThat(result.itemCount()).isEqualTo(2);
        assertThat(result.truncated()).isTrue();
        assertThat(result.excluded()).containsEntry("MAX_ITEMS_EXCEEDED", 1);
        assertThat(items(parse(result))).hasSize(2);
    }

    @Test
    void feedNeverContainsInternalOrB2bFieldNames() {
        String xml = new String(GoogleMerchantFeedBuilder.build(List.of(row("KS-9", "10")), CONFIG, Instant.EPOCH).xml(), StandardCharsets.UTF_8)
            .toLowerCase();
        assertThat(xml).doesNotContain("fiyat1", "cost", "erp", "compare_at", "sale_price");
    }

    @Test
    void etagIsStableForSameContent() {
        FeedResult a = GoogleMerchantFeedBuilder.build(List.of(row("KS-1", "10")), CONFIG, Instant.EPOCH);
        FeedResult b = GoogleMerchantFeedBuilder.build(List.of(row("KS-1", "10")), CONFIG, Instant.now());
        assertThat(a.etag()).isEqualTo(b.etag());
    }
}
