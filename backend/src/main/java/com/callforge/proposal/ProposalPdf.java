package com.callforge.proposal;

import com.callforge.proposal.ProposalModel.Snapshot;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Currency;
import java.util.Locale;
import java.util.Map;

/**
 * Renders a proposal snapshot to PDF: a Thymeleaf template (text is HTML-escaped) laid out by
 * OpenHTMLtoPDF with an embedded DejaVu font, so Hungarian accents (ő, ű) print correctly.
 */
@Component
class ProposalPdf {

    private static final Map<String, Map<String, String>> LABELS = Map.of(
            "hu", Map.ofEntries(Map.entry("proposal", "Árajánlat"), Map.entry("issuer", "Ajánlatadó"),
                    Map.entry("customer", "Megrendelő"), Map.entry("date", "Kelt"), Map.entry("validUntil", "Érvényes"),
                    Map.entry("item", "Tétel"), Map.entry("qty", "Mennyiség"), Map.entry("unitPrice", "Egységár"),
                    Map.entry("vat", "ÁFA"), Map.entry("net", "Nettó"), Map.entry("subtotal", "Részösszeg"),
                    Map.entry("discount", "Kedvezmény"), Map.entry("netTotal", "Nettó összesen"),
                    Map.entry("vatTotal", "ÁFA összesen"), Map.entry("gross", "Bruttó végösszeg"),
                    Map.entry("terms", "Feltételek"), Map.entry("taxNumber", "Adószám"), Map.entry("version", "verzió"),
                    Map.entry("contact", "Kapcsolattartó")),
            "en", Map.ofEntries(Map.entry("proposal", "Proposal"), Map.entry("issuer", "From"),
                    Map.entry("customer", "Prepared for"), Map.entry("date", "Date"), Map.entry("validUntil", "Valid until"),
                    Map.entry("item", "Item"), Map.entry("qty", "Qty"), Map.entry("unitPrice", "Unit price"),
                    Map.entry("vat", "VAT"), Map.entry("net", "Net"), Map.entry("subtotal", "Subtotal"),
                    Map.entry("discount", "Discount"), Map.entry("netTotal", "Net total"),
                    Map.entry("vatTotal", "VAT total"), Map.entry("gross", "Total"),
                    Map.entry("terms", "Terms"), Map.entry("taxNumber", "Tax number"), Map.entry("version", "version"),
                    Map.entry("contact", "Contact")));

    private final TemplateEngine engine;

    ProposalPdf() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        resolver.setCacheable(true);
        this.engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
    }

    String html(Snapshot snapshot) {
        Context ctx = new Context();
        ctx.setVariable("p", snapshot);
        ctx.setVariable("l", LABELS.getOrDefault(snapshot.locale(), LABELS.get("en")));
        ctx.setVariable("fmt", new Formatter(snapshot.locale(), snapshot.currency()));
        ctx.setVariable("accent", snapshot.accentColor() != null ? snapshot.accentColor() : "#2563eb");
        return engine.process("proposal", ctx);
    }

    byte[] render(Snapshot snapshot) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.useFont(() -> stream("fonts/DejaVuSans.ttf"), "DejaVu Sans", 400, FontStyle.NORMAL, true);
            builder.useFont(() -> stream("fonts/DejaVuSans-Bold.ttf"), "DejaVu Sans", 700, FontStyle.NORMAL, true);
            builder.withHtmlContent(html(snapshot), null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static java.io.InputStream stream(String path) {
        try {
            return new ClassPathResource(path).getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Locale-aware number, money and date formatting for the template. */
    public static final class Formatter {
        private final Locale locale;
        private final String currency;

        Formatter(String locale, String currency) {
            this.locale = "hu".equals(locale) ? Locale.forLanguageTag("hu-HU") : Locale.forLanguageTag("en-GB");
            this.currency = currency;
        }

        public String money(BigDecimal value) {
            NumberFormat f = NumberFormat.getCurrencyInstance(locale);
            f.setCurrency(Currency.getInstance(currency));
            int digits = "HUF".equals(currency) ? 0 : 2;
            f.setMinimumFractionDigits(digits);
            f.setMaximumFractionDigits(digits);
            return f.format(value);
        }

        public String number(BigDecimal value) {
            NumberFormat f = NumberFormat.getNumberInstance(locale);
            f.setMaximumFractionDigits(3);
            return f.format(value);
        }

        public String percent(BigDecimal value) {
            return number(value) + "%";
        }

        public String date(LocalDate date) {
            return date == null ? "" : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date);
        }

        public String date(java.time.Instant instant) {
            return date(LocalDate.ofInstant(instant, ZoneId.of("Europe/Budapest")));
        }
    }
}
