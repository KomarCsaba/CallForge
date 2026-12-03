package com.callforge.script;

import com.callforge.script.ScriptContent.Response;
import com.callforge.script.ScriptContent.Step;
import com.callforge.script.ScriptViews.SaveObjection;

import java.util.List;

/** Starter script and objections seeded into every new workspace. */
record DefaultScript(String name, ScriptContent content, List<SaveObjection> objections) {

    static DefaultScript forLocale(String locale) {
        return "en".equals(locale) ? english() : hungarian();
    }

    private static DefaultScript hungarian() {
        return new DefaultScript("Alap hideghívás", new ScriptContent("open", List.of(
                new Step("open", "Bemutatkozás",
                        "Jó napot kívánok, {{rep}} vagyok. {{contact}}-val/vel beszélek, a(z) {{company}} részéről?\n"
                                + "Azért keresem, mert {{industry}} területen működő cégeknek segítünk: {{offer}}. Van két perce?",
                        List.of(new Response("Igen, hallgatom", "need"), new Response("Most nem alkalmas", "later"),
                                new Response("Nem érdekli", "objection"))),
                new Step("need", "Igényfelmérés",
                        "Hogyan oldják meg ezt most? Mi az, ami a legtöbb fejfájást okozza ezen a területen?",
                        List.of(new Response("Van konkrét probléma", "close"), new Response("Elégedett a jelenlegivel", "objection"))),
                new Step("close", "Következő lépés",
                        "Ez alapján szerintem tudnánk segíteni. Javaslom, hogy küldjek egy rövid ajánlatot, és egyeztessünk "
                                + "egy 20 perces bemutatót. Kedd vagy csütörtök délelőtt alkalmasabb?",
                        List.of(new Response("Időpont egyeztetve", null), new Response("Előbb ajánlatot kér", null))),
                new Step("later", "Visszahívás",
                        "Természetesen. Mikor hívhatom vissza? (Rögzítsd a visszahívást a hívás eredményénél.)",
                        List.of()),
                new Step("objection", "Kifogáskezelés",
                        "Megértem. Sokan mondták ezt elsőre – meg tudná mondani, mi a fő ok? (Nézd meg a kifogáskezelési listát.)",
                        List.of(new Response("Sikerült kezelni", "need"), new Response("Végleges nem", null))))),
                List.of(
                        new SaveObjection("Nincs rá időm.", "Teljesen megértem, ezért csak két percet kérek: ha nem releváns, azonnal elengedem.", "Idő", 10),
                        new SaveObjection("Küldjön egy e-mailt.", "Szívesen. Hogy a megfelelő anyagot küldjem: mi a legfontosabb szempont önöknek?", "Halogatás", 20),
                        new SaveObjection("Túl drága.", "Az ár mellett nézzük meg, mennyi időt vagy bevételt hoz vissza – egy rövid számítással megmutatom.", "Ár", 30),
                        new SaveObjection("Már van szolgáltatónk.", "Ez jó hír. Mi az, amit a jelenlegi megoldásban javítana, ha tehetné?", "Versenytárs", 40)));
    }

    private static DefaultScript english() {
        return new DefaultScript("Basic cold call", new ScriptContent("open", List.of(
                new Step("open", "Introduction",
                        "Hi, this is {{rep}}. Am I speaking with {{contact}} from {{company}}?\n"
                                + "I'm calling because we help {{industry}} companies with {{offer}}. Do you have two minutes?",
                        List.of(new Response("Yes, go ahead", "need"), new Response("Bad time", "later"),
                                new Response("Not interested", "objection"))),
                new Step("need", "Discovery",
                        "How do you handle this today? What causes the most headaches in that area?",
                        List.of(new Response("Has a concrete problem", "close"), new Response("Happy with current setup", "objection"))),
                new Step("close", "Next step",
                        "Based on that I think we can help. I suggest I send a short proposal and we book a 20-minute demo. "
                                + "Would Tuesday or Thursday morning work better?",
                        List.of(new Response("Meeting booked", null), new Response("Wants a proposal first", null))),
                new Step("later", "Callback",
                        "Of course. When can I call you back? (Record the callback in the call outcome.)",
                        List.of()),
                new Step("objection", "Objection handling",
                        "I understand. Many people say that at first – may I ask what the main reason is? (See the objection list.)",
                        List.of(new Response("Objection handled", "need"), new Response("Final no", null))))),
                List.of(
                        new SaveObjection("I don't have time.", "Totally understand – that's why I only ask for two minutes; if it's not relevant I'll let you go.", "Time", 10),
                        new SaveObjection("Just send me an email.", "Happy to. So I send the right thing: what matters most to you here?", "Stalling", 20),
                        new SaveObjection("It's too expensive.", "Besides the price, let's look at the time or revenue it gives back – I can show you a quick estimate.", "Price", 30),
                        new SaveObjection("We already have a provider.", "Great. If you could change one thing about the current solution, what would it be?", "Competitor", 40)));
    }
}
