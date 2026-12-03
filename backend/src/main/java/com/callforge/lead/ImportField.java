package com.callforge.lead;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** Lead fields a column can be mapped to, with header synonyms used for automatic mapping. */
public enum ImportField {
    COMPANY_NAME("cegnev", "ceg", "ceg neve", "vallalkozas", "company", "company name", "business", "business name", "nev", "name"),
    CONTACT_NAME("kapcsolattarto", "kapcsolattarto neve", "contact", "contact name", "full name", "ugyintezo"),
    JOB_TITLE("pozicio", "beosztas", "job title", "title", "position", "role"),
    EMAIL("email", "e-mail", "e-mail cim", "email address", "mail"),
    PHONE("telefon", "telefonszam", "tel", "phone", "phone number", "mobile", "mobil"),
    PHONE_2("telefon 2", "telefonszam 2", "masodik telefon", "phone 2", "secondary phone", "other phone"),
    WEBSITE("weboldal", "honlap", "web", "website", "url", "site"),
    CITY("varos", "telepules", "city", "town", "helyseg"),
    ADDRESS("cim", "address", "street", "utca"),
    COUNTRY("orszag", "country"),
    INDUSTRY("iparag", "tevekenyseg", "industry", "category", "kategoria", "sector"),
    ESTIMATED_VALUE("becsult ertek", "ertek", "estimated value", "value", "deal value"),
    NOTES("megjegyzes", "jegyzet", "notes", "note", "comment");

    private final List<String> synonyms;

    ImportField(String... synonyms) {
        this.synonyms = java.util.Arrays.stream(synonyms).map(ImportField::normalize).toList();
    }

    boolean matches(String header) {
        String n = normalize(header);
        return synonyms.contains(n);
    }

    static String normalize(String s) {
        if (s == null) return "";
        String noAccents = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return noAccents.toLowerCase(Locale.ROOT).replaceAll("[_\\-.:]+", " ").replaceAll("\\s+", " ").trim();
    }
}
