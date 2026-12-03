package com.callforge.discovery;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLSession;
import java.io.IOException;
import java.io.InputStream;
import java.net.IDN;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Technical check of a public website: reachability, HTTPS, mobile readiness and signs of outdated
 * technology. Only the home page is fetched, as a normal visitor would.
 *
 * <p>Server-side request forgery protection: only http/https on the default ports, every redirect hop is
 * resolved and refused if any address is private, loopback, link-local, multicast or otherwise not
 * public; at most 5 redirects, 2 MB and 10 seconds.
 */
@Component
class WebsiteAnalyzer {

    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final Pattern JQUERY = Pattern.compile("jquery[-.]?(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:\\.min)?\\.js", Pattern.CASE_INSENSITIVE);
    private static final Pattern COPYRIGHT = Pattern.compile("(?:©|&copy;|copyright)\\s*(?:\\d{4}\\s*[-–]\\s*)?(\\d{4})", Pattern.CASE_INSENSITIVE);

    enum Severity { HIGH, MEDIUM, LOW }

    record Issue(String code, Severity severity) {
    }

    record Result(boolean reachable, @Nullable String finalUrl, @Nullable Integer httpStatus, boolean https,
                  @Nullable Boolean httpsRedirect, @Nullable Long responseMs, @Nullable Integer pageBytes,
                  @Nullable String title, @Nullable String description, @Nullable String generator,
                  @Nullable Integer copyrightYear, @Nullable String jqueryVersion, @Nullable Instant certificateExpiresAt,
                  int score, List<Issue> issues) {
    }

    private record Fetched(URI uri, int status, byte[] body, long millis, @Nullable Instant certExpiry) {
    }

    static final class BlockedException extends IOException {
        BlockedException(String message) {
            super(message);
        }
    }

    private final boolean allowPrivate;
    private final HttpClient client;

    WebsiteAnalyzer(@Value("${callforge.discovery.allow-private-addresses:false}") boolean allowPrivate) {
        this.allowPrivate = allowPrivate;
        this.client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5)).build();
    }

    /** The registrable host of a URL, lower case and without {@code www.}; empty if it is not a usable web address. */
    static Optional<String> domainOf(@Nullable String url) {
        return authority(url).map(a -> {
            String host = a.contains(":") ? a.substring(0, a.lastIndexOf(':')) : a;
            return host.startsWith("www.") ? host.substring(4) : host;
        });
    }

    private static final Pattern AUTHORITY = Pattern.compile("^(?:https?://)?(?:[^/?#@]*@)?([^/?#:@\\s]+)(?::(\\d{1,5}))?(?:[/?#].*)?$",
            Pattern.CASE_INSENSITIVE);

    /** Host (as ASCII, lower case) and optional port of a web address; empty if it is not one. */
    static Optional<String> authority(@Nullable String url) {
        if (url == null || url.isBlank()) return Optional.empty();
        Matcher m = AUTHORITY.matcher(url.trim());
        if (!m.matches()) return Optional.empty();
        try {
            String host = IDN.toASCII(m.group(1)).toLowerCase(Locale.ROOT);
            if (!host.contains(".") || host.startsWith(".") || host.endsWith(".")) return Optional.empty();
            return Optional.of(m.group(2) == null ? host : host + ":" + m.group(2));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    Result analyze(String url) {
        Optional<String> parsed = authority(url);
        if (parsed.isEmpty()) {
            return new Result(false, null, null, false, null, null, null, null, null, null, null, null, null, 0,
                    List.of(new Issue("UNREACHABLE", Severity.HIGH)));
        }
        String authority = parsed.get();
        Fetched page = null;
        boolean https = false;
        try {
            page = fetch(URI.create("https://" + authority + "/"));
            https = true;
        } catch (IOException e) {
            if (e instanceof BlockedException) return blocked();
        }
        Boolean redirectsToHttps = null;
        try {
            if (https) {
                redirectsToHttps = redirectsToHttps(URI.create("http://" + authority + "/"));
            } else {
                page = fetch(URI.create("http://" + authority + "/"));
                https = "https".equals(page.uri().getScheme());
            }
        } catch (IOException e) {
            if (e instanceof BlockedException) return blocked();
        }
        if (page == null) {
            return new Result(false, null, null, false, null, null, null, null, null, null, null, null, null, 0,
                    List.of(new Issue("UNREACHABLE", Severity.HIGH)));
        }
        return evaluate(page, https, redirectsToHttps);
    }

    private Result blocked() {
        return new Result(false, null, null, false, null, null, null, null, null, null, null, null, null, 0,
                List.of(new Issue("BLOCKED_ADDRESS", Severity.HIGH)));
    }

    private Result evaluate(Fetched page, boolean https, @Nullable Boolean redirectsToHttps) {
        List<Issue> issues = new ArrayList<>();
        int score = 100;
        if (page.status() >= 400) {
            issues.add(new Issue("HTTP_ERROR", Severity.HIGH));
            score -= 50;
        }
        if (!https) {
            issues.add(new Issue("NO_HTTPS", Severity.HIGH));
            score -= 25;
        } else if (Boolean.FALSE.equals(redirectsToHttps)) {
            issues.add(new Issue("NO_HTTPS_REDIRECT", Severity.LOW));
            score -= 5;
        }
        if (page.certExpiry() != null && page.certExpiry().isBefore(Instant.now().plus(Duration.ofDays(21)))) {
            issues.add(new Issue("CERTIFICATE_EXPIRING", Severity.MEDIUM));
            score -= 10;
        }
        if (page.millis() > 3000) {
            issues.add(new Issue("SLOW", Severity.MEDIUM));
            score -= 10;
        }
        Document doc = Jsoup.parse(new String(page.body(), StandardCharsets.UTF_8), page.uri().toString());
        boolean viewport = doc.selectFirst("meta[name=viewport]") != null;
        if (!viewport) {
            issues.add(new Issue("NOT_MOBILE_FRIENDLY", Severity.HIGH));
            score -= 25;
        }
        String title = doc.title().isBlank() ? null : truncate(doc.title().trim(), 300);
        if (title == null) {
            issues.add(new Issue("NO_TITLE", Severity.LOW));
            score -= 5;
        }
        String description = Optional.ofNullable(doc.selectFirst("meta[name=description]")).map(e -> e.attr("content").trim())
                .filter(d -> !d.isEmpty()).map(d -> truncate(d, 500)).orElse(null);
        if (description == null) {
            issues.add(new Issue("NO_DESCRIPTION", Severity.LOW));
            score -= 5;
        }
        String generator = Optional.ofNullable(doc.selectFirst("meta[name=generator]")).map(e -> e.attr("content").trim())
                .filter(g -> !g.isEmpty()).map(g -> truncate(g, 100)).orElse(null);
        Integer copyrightYear = null;
        Matcher c = COPYRIGHT.matcher(doc.body() == null ? "" : doc.body().text());
        while (c.find()) {
            int y = Integer.parseInt(c.group(1));
            if (y > 1990 && y <= Year.now().getValue() && (copyrightYear == null || y > copyrightYear)) copyrightYear = y;
        }
        if (copyrightYear != null && copyrightYear < Year.now().getValue() - 2) {
            issues.add(new Issue("OUTDATED_COPYRIGHT", Severity.MEDIUM));
            score -= 10;
        }
        String jquery = null;
        for (Element script : doc.select("script[src]")) {
            Matcher m = JQUERY.matcher(script.attr("src"));
            if (m.find()) {
                jquery = m.group(1) + "." + m.group(2) + (m.group(3) != null ? "." + m.group(3) : "");
                if (Integer.parseInt(m.group(1)) < 3) {
                    issues.add(new Issue("OUTDATED_JQUERY", Severity.MEDIUM));
                    score -= 10;
                }
                break;
            }
        }
        if (!doc.select("embed[src$=.swf], object[data$=.swf], param[value$=.swf]").isEmpty()) {
            issues.add(new Issue("USES_FLASH", Severity.HIGH));
            score -= 20;
        }
        if (page.body().length > 1024 * 1024) {
            issues.add(new Issue("HEAVY_PAGE", Severity.LOW));
            score -= 5;
        }
        return new Result(true, page.uri().toString(), page.status(), https, redirectsToHttps, page.millis(), page.body().length,
                title, description, generator, copyrightYear, jquery, page.certExpiry(), Math.max(score, 0), issues);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private boolean redirectsToHttps(URI uri) throws IOException {
        HttpResponse<InputStream> response = send(uri);
        try (InputStream ignored = response.body()) {
            int status = response.statusCode();
            return status >= 300 && status < 400 && response.headers().firstValue("location")
                    .map(l -> uri.resolve(l.trim()).getScheme()).filter("https"::equalsIgnoreCase).isPresent();
        }
    }

    private Fetched fetch(URI start) throws IOException {
        URI uri = start;
        long started = System.nanoTime();
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpResponse<InputStream> response = send(uri);
            int status = response.statusCode();
            if (status >= 300 && status < 400 && response.headers().firstValue("location").isPresent()) {
                response.body().close();
                uri = uri.resolve(response.headers().firstValue("location").orElseThrow().trim());
                continue;
            }
            byte[] body;
            try (InputStream in = response.body()) {
                body = in.readNBytes(MAX_BYTES);
            }
            long millis = Duration.ofNanos(System.nanoTime() - started).toMillis();
            return new Fetched(uri, status, body, millis, response.sslSession().map(WebsiteAnalyzer::certificateExpiry).orElse(null));
        }
        throw new IOException("Too many redirects");
    }

    private HttpResponse<InputStream> send(URI uri) throws IOException {
        guard(uri);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("User-Agent", "CallForgeSiteCheck/1.0")
                .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5").GET().build();
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /** Refuses anything that is not a public web address. Called for every hop, before connecting. */
    void guard(URI uri) throws IOException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) throw new BlockedException("Scheme not allowed: " + scheme);
        if (uri.getRawUserInfo() != null) throw new BlockedException("Credentials in URL");
        String host = uri.getHost();
        if (host == null || host.isBlank()) throw new BlockedException("No host");
        if (allowPrivate) return;
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) throw new BlockedException("Port not allowed: " + port);
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new IOException("Unknown host", e);
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) throw new BlockedException("Address not allowed: " + host);
        }
    }

    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            if (first == 0 || first >= 224) return false;                       // "this network", multicast, reserved
            if (first == 100 && second >= 64 && second <= 127) return false;   // carrier-grade NAT
            if (first == 192 && second == 0 && (b[2] & 0xff) == 0) return false;
            if (first == 198 && (second == 18 || second == 19)) return false;   // benchmarking
            return true;
        }
        if (a instanceof Inet6Address) {
            int first = b[0] & 0xff;
            if ((first & 0xfe) == 0xfc) return false;                            // unique local fc00::/7
            boolean mapped = true;                                              // ::ffff:a.b.c.d
            for (int i = 0; i < 10; i++) mapped &= b[i] == 0;
            if (mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
                try {
                    return isPublic(InetAddress.getByAddress(new byte[]{b[12], b[13], b[14], b[15]}));
                } catch (UnknownHostException e) {
                    return false;
                }
            }
            return (first & 0xe0) == 0x20;                                      // only global unicast 2000::/3
        }
        return false;
    }

    private static @Nullable Instant certificateExpiry(SSLSession session) {
        try {
            Certificate[] chain = session.getPeerCertificates();
            if (chain.length > 0 && chain[0] instanceof X509Certificate x509) return x509.getNotAfter().toInstant();
        } catch (javax.net.ssl.SSLPeerUnverifiedException e) {
            return null;
        }
        return null;
    }
}
