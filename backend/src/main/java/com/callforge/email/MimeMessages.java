package com.callforge.email;

import com.callforge.email.MailProvider.OutgoingMail;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Builds a minimal RFC 5322 plain-text message (UTF-8, base64 body) for APIs that take raw MIME. */
final class MimeMessages {

    private MimeMessages() {
    }

    static String build(OutgoingMail mail) {
        String from = mail.fromName() == null ? mail.from() : encodeWord(mail.fromName()) + " <" + mail.from() + ">";
        String body = Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(mail.body().getBytes(StandardCharsets.UTF_8));
        return "From: " + header(from) + "\r\n"
                + "To: " + header(mail.to()) + "\r\n"
                + "Subject: " + encodeWord(mail.subject()) + "\r\n"
                + "MIME-Version: 1.0\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n"
                + "Content-Transfer-Encoding: base64\r\n"
                + "\r\n" + body + "\r\n";
    }

    /** RFC 2047 encoded word, so accents in names and subjects survive. */
    static String encodeWord(String text) {
        String clean = header(text);
        boolean ascii = clean.chars().allMatch(c -> c >= 0x20 && c < 0x7f);
        if (ascii) return clean;
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(clean.getBytes(StandardCharsets.UTF_8)) + "?=";
    }

    /** Header values must not contain line breaks (header injection). */
    static String header(String value) {
        return value.replaceAll("[\\r\\n]+", " ").trim();
    }
}
