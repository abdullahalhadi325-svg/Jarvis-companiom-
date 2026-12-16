package com.hadi.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * On-device reflexes: instant commands handled locally, no network.
 * Anything not understood is escalated to Backend.escalate(...);
 * if even that is unavailable, Hadi gets an honest reply, never a fake one.
 *
 * History is recorded by the caller (MainActivity), not duplicated here.
 * Bangla (script + Banglish) and English commands both work.
 */
public final class Reflex {

    public interface Cb {
        void reply(String text);
    }

    private Reflex() {}

    private static boolean torchOn = false;

    // =========================================================================
    // Entry point
    // =========================================================================
    public static void handle(final Activity a, String rawInput, final Cb cb) {
        execute(a, rawInput, cb);
    }

    /**
     * Same command engine as handle(...), callable from any Context —
     * the overlay orb service (no Activity) runs commands through here.
     * Replies may arrive on any thread and more than once when a
     * question escalates to Muse (interim line, then the answer).
     */
    public static void execute(final Context a, String rawInput, final Cb cb) {
        if (cb == null) return;
        final String input = rawInput == null ? "" : rawInput.trim();
        if (a == null || input.isEmpty()) {
            cb.reply("কিছু শুনতে পাইনি, Hadi। আবার বলো।");
            return;
        }
        final Cb wrapped = new Cb() {
            @Override public void reply(String text) {
                String t = text == null || text.trim().isEmpty()
                        ? "হুম, উত্তরটা ফাঁকা এলো। আবার চেষ্টা করো।"
                        : stripEmoji(text).trim();
                cb.reply(t);
            }
        };

        String q = normalize(input);
        // Pending azan / no-response / qaza note: OK and snooze win over
        // small talk ("ok" here means "I am going", not chit-chat).
        try {
            if (Schedule.anythingPending(a)) {
                if (isSnoozePhrase(q)) {
                    wrapped.reply(Schedule.snoozeNoResponse(a));
                    return;
                }
                if (isAckPhrase(q)) {
                    String r = Schedule.ackPending(a, "voice/text OK");
                    if (r != null) { wrapped.reply(r); return; }
                }
            }
            // Any other command proves he is awake: stand the call
            // escalation down (azan ladder still needs its own OK).
            Schedule.noteResponse(a, "command");
        } catch (Throwable ignored) {}
        try {
            if (dispatch(a, input, q, wrapped)) return;
        } catch (Exception e) {
            wrapped.reply("ওটা করতে গিয়ে আটকে গেলাম ("+ e.getClass().getSimpleName() + ")। আবার বলো তো।");
            return;
        }

        // Only unknown/complex things reach here: small talk and every
        // known reflex above are answered on-device, instantly.
        // Say so clearly in Bangla, then escalate to Muse.
        wrapped.reply("বুঝেছি boss, এটা Muse-কে পাঠাচ্ছি — উত্তর এলে বলছি।");
        try {
            Backend.escalate(a, input, wrapped);
        } catch (Throwable t) {
            wrapped.reply("দুঃখিত Hadi, এটা Muse-কে পাঠাতে পারলাম না — "
                    + "যোগাযোগে সমস্যা হচ্ছে। একটু পরে আবার বলো, "
                    + "অথবা \"help\" বললে আমি নিজে যা যা পারি দেখিয়ে দিচ্ছি।");
        }
    }

    /** @return true if handled locally. */
    private static boolean dispatch(Context a, String input, String q, Cb cb) {
        // Routine engine first: briefing/review/qaza, protected-rule
        // cancellations and reminder cancel must not be swallowed by
        // small talk or the prayer-time branch ("azan off" is not a
        // prayer-time question).
        if (routineCommand(a, input, q, cb)) return true;
        // Local brain first: greetings and small talk are answered here,
        // instantly, in Bangla — they NEVER escalate to Muse.
        String talk = smallTalk(q);
        if (talk != null) {
            cb.reply(talk);
            return true;
        }

        // What can you do ------------------------------------------------------
        if (isHelp(q)) {
            cb.reply(helpText());
            return true;
        }

        // "hey jarvis, open youtube" / "ok torch on" / "সালাম, ব্যাটারি কত" —
        // drop the greeting/address prefix and run the real command.
        // Only when what follows is something known, so a complex question
        // that merely starts with "hi" still escalates untouched.
        String stripped = stripLeadingAddress(q);
        if (stripped != null && looksKnown(stripped)) {
            return dispatch(a, stripped, stripped, cb);
        }
        // "torch on jarvis" / "ব্যাটারি কত boss" — same at the tail.
        // (Not for call/open, where the last word may be a name.)
        if (!q.startsWith("call ") && !q.startsWith("phone ")
                && !q.startsWith("open ")) {
            String noTail = stripTrailingAddress(q);
            if (!noTail.equals(q) && looksKnown(noTail)) {
                return dispatch(a, noTail, noTail, cb);
            }
        }

        // Torch ------------------------------------------------------------------
        if (containsAny(q, "torch", "flashlight", "flash light", "টর্চ", "লাইট জ্বালাও","লাইট জালাও", "লাইট বন্ধ")) {
            boolean wantOn;
            if (containsAny(q, "off", "bondho", "বন্ধ", "নিভাও", "নেভাও")) {
                wantOn = false;
            } else if (containsAny(q, "on", "jalo", "জ্বালাও", "জালাও", "চালু")) {
                wantOn = true;
            } else {
                wantOn = !torchOn;
            }
            cb.reply(setTorch(a, wantOn));
            return true;
        }

        // Wake word on/off ---------------------------------------------------------
        if (containsAny(q, "wake word", "wakeword")) {
            if (containsAny(q, "off", "bondho", "বন্ধ", "stop")) {
                WakeService.stop(a);
                cb.reply("Wake word বন্ধ করে দিলাম।");
            } else {
                WakeService.start(a);
                cb.reply("Wake word চালু — \"Jarvis\" বললেই শুনবো। "+ "Mic permission দেওয়া না থাকলে Permissions থেকে দাও।");
            }
            return true;
        }

        // Focus ----------------------------------------------------------------------
        if (containsAny(q, "emergency pass", "ইমার্জেন্সি পাস")) {
            FocusStore.pass(a);
            cb.reply("Emergency pass দিলাম — " + FocusStore.PASS_MINUTES
                    + " মিনিট blocked app খুলবে। তারপর আবার lock।");
            return true;
        }
        if (q.startsWith("focus") || q.contains("ফোকাস")) {
            if (containsAny(q, "off", "stop", "bondho", "বন্ধ", "শেষ")) {
                FocusStore.set(a, 0L);
                cb.reply("Focus lock বন্ধ করে দিলাম।");
                return true;
            }
            Integer mins = parseMinutes(q);
            if (mins != null && mins > 0) {
                FocusStore.set(a, System.currentTimeMillis() + mins * 60_000L);
                cb.reply("Focus lock চালু — " + mins + " মিনিট। "+ FocusStore.state(a));
                return true;
            }
            cb.reply(FocusStore.state(a)
                    + "\nচালু করতে বলো: \"focus 25 minutes\"।");
            return true;
        }

        // Reminder list (before create, since it also contains "remind") ------------
        if (containsAny(q, "reminder list", "reminders", "আমার reminder","reminder dekhao", "reminder দেখাও")) {
            cb.reply(Schedule.text(a));
            return true;
        }

        // Reminder ---------------------------------------------------------------------
        if (containsAny(q, "remind", "reminder", "mone koriye", "মনে করিয়ে","মনে করাইয়া", "রিমাইন্ডার")) {
            cb.reply(makeReminder(a, input, q));
            return true;
        }

        // Prayer -------------------------------------------------------------------------
        if (containsAny(q, "prayer", "namaz", "azan", "নামাজ", "আজান","ফজর", "মাগরিব", "এশা")) {
            double[] ll = latLon(a);
            Calendar now = Calendar.getInstance();
            String extra = "\nকাযা বাকি: " + Schedule.qazaTotal(a) + " ওয়াক্ত।";
            if (Schedule.azanPending(a) != null) {
                extra += "\nBoss, একটা নামাজের reminder এখনো pending — "
                        + "পড়া হলে OK বলো।";
            }
            cb.reply("আজকের নামাজের সময়:\n"+ Prayer.summary(ll[0], ll[1], now).replace(" · ", "\n")
                    + "\nপরের নামাজ: " + Prayer.next(ll[0], ll[1], now) + extra);
            return true;
        }

        // Call a contact ------------------------------------------------------------------
        if (q.startsWith("call ") || q.startsWith("phone ")
                || q.contains("কল করো") || q.contains("ফোন করো")
                || q.contains("call koro") || q.contains("phone koro")) {
            cb.reply(callContact(a, input, q));
            return true;
        }

        // Device facts ----------------------------------------------------------------------
        if (containsAny(q, "battery", "charge", "ব্যাটারি", "চার্জ")) {
            cb.reply(firstLines(DeviceInfo.summary(a), 2));
            return true;
        }
        if (containsAny(q, "storage", "space", "স্টোরেজ", "জায়গা কত","মেমোরি কত")) {
            cb.reply(storageAnswer(a));
            return true;
        }
        if (containsAny(q, "usage", "data khoroch", "ডাটা খরচ", "data usage")) {
            cb.reply(DeviceInfo.usage(a));
            return true;
        }
        if (containsAny(q, "notification", "নোটিফিকেশন")) {
            if (containsAny(q, "important", "joruri", "জরুরি")) {
                cb.reply(JarvisNotificationListenerService.importantText(a));
            } else {
                cb.reply(JarvisNotificationListenerService.digestText(a));
            }
            return true;
        }
        if (containsAny(q, "organizer", "duplicate", "ডুপ্লিকেট", "file sajao","ফাইল সাজাও")) {
            cb.reply(DeviceInfo.organizer(a));
            return true;
        }
        if (q.equals("contacts") || containsAny(q, "contact list","কন্টাক্ট লিস্ট", "contacts dekhao")) {
            cb.reply(DeviceInfo.contacts(a));
            return true;
        }
        if (containsAny(q, "device", "phone info", "ফোনের অবস্থা","summary", "সামারি")) {
            cb.reply(DeviceInfo.summary(a));
            return true;
        }
        // Date / day / time — all local, answered in Bangla -------------------
        boolean wantDate = hasWordAny(q, "date", "tarikh", "day")
                || containsAny(q, "তারিখ", "আজ কী বার", "আজ কি বার",
                        "ajke ki bar", "aj ki bar", "কোন দিন", "কী বার",
                        "কি বার", "আজকের দিন", "ajker din", "what day",
                        "কোন মাস", "kon mash", "কোন বছর", "kon bochor");
        boolean wantTime = hasWordAny(q, "time", "koyta", "somoy")
                || containsAny(q, "কয়টা", "সময় কত", "এখন কয়টা",
                        "বাজে কয়টা", "সময়টা", "what time", "current time",
                        "ekhon koyta", "koyta baje");
        if (wantDate && wantTime) {
            cb.reply(dateAnswer() + "\n" + timeAnswer());
            return true;
        }
        if (wantDate) {
            cb.reply(dateAnswer());
            return true;
        }
        if (wantTime) {
            cb.reply(timeAnswer());
            return true;
        }

        // Open an app ----------------------------------------------------------------------------
        String appQuery = appQueryOf(input, q);
        if (appQuery != null && !appQuery.isEmpty()) {
            String result = openApp(a, appQuery);
            if (result != null) {
                cb.reply(result);
                return true;
            }
            cb.reply("\"" + appQuery + "\" নামে কোনো app পেলাম না, Hadi। "+ "নামটা আরেকবার ঠিক করে বলো।");
            return true;
        }

        // Bare app name ("youtube", "ফেসবুক") — exact match only, so a
        // question that merely mentions an app still reaches the brain.
        if (q.split("\\s+").length <= 3) {
            String result = openAppExact(a, input.trim());
            if (result != null) {
                cb.reply(result);
                return true;
            }
        }

        return false; // -> Backend
    }

    // =========================================================================
    // Local brain: small talk (never escalates)
    // =========================================================================
    private static int pickCounter = (int) (System.currentTimeMillis() % 97);

    /** Rotate through replies so Jarvis doesn't sound like a tape recorder. */
    private static String pick(String... options) {
        int i = pickCounter++;
        if (i < 0) i = -i;
        return options[i % options.length];
    }

    private static String helpText() {
        return "আমি নিজে, on-device যা যা পারি:\n"
                + "• গল্পগুজব — \"hi\", \"কেমন আছো\", \"একটা joke বলো\"\n"
                + "• \"open YouTube\" / \"ফেসবুক খোলো\" — app খোলা\n"
                + "• \"torch on/off\" — টর্চ\n"
                + "• \"battery\", \"storage\", \"usage\", \"device\" — ফোনের হিসাব\n"
                + "• \"কয়টা বাজে\", \"আজ কী বার\", \"আজকের তারিখ\", \"নামাজের সময়\"\n"
                + "• \"remind me in 10 minutes to drink water\" — reminder\n"
                + "• \"call <নাম>\" — contact-কে call\n"
                + "• \"focus 25 minutes\" / \"focus off\" / \"emergency pass\"\n"
                + "• \"notifications\", \"important notifications\", \"contacts\", \"organizer\"\n"
                + "• \"briefing\", \"night plan\", \"review\", \"qaza koto\"\n"
                + "• নামাজের reminder এলে \"OK\" / \"snooze\"\n"
                + "এর বাইরে বড় বা কঠিন কিছু হলে Muse-কে পাঠিয়ে দেবো।";
    }

    private static boolean isHelp(String q) {
        if (wordCount(q) > 6 || hasDeviceCommand(q)) return false;
        return hasWordAny(q, "help")
                || containsAny(q, "ki ki paro", "কী কী পারো", "কি কি পারো",
                        "তুমি কী পারো", "তুমি কি পারো", "what can you do",
                        "ki korte paro", "কী করতে পারো", "কি করতে পারো",
                        "capabilities", "ki paro", "কী পারো");
    }

    /** A real device command hiding in the sentence — small talk must not
     *  swallow it ("কেমন আছো, ব্যাটারি কত" is a battery question). */
    private static boolean hasDeviceCommand(String q) {
        return hasWordAny(q, "open", "call", "phone", "torch", "battery",
                        "storage", "remind", "reminder", "focus", "namaz",
                        "prayer", "koyta", "tarikh")
                || containsAny(q, "খোলো", "টর্চ", "ব্যাটারি", "স্টোরেজ",
                        "মনে করিয়ে", "কল করো", "ফোকাস", "নামাজ", "কয়টা",
                        "তারিখ", "নোটিফিকেশন", "notification", "organizer",
                        "wake word", "emergency pass", "briefing",
                        "night plan", "review", "qaza", "কাযা",
                        "exception", "snooze", "important notification");
    }

    /** Does this look like something handled locally (command or small talk)? */
    private static boolean looksKnown(String q) {
        if (q == null || q.isEmpty()) return false;
        if (hasDeviceCommand(q) || isHelp(q)) return true;
        return containsAny(q, "kemon", "কেমন", "khobor", "খবর", "joke",
                "জোক", "thanks", "dhonnobad", "ধন্যবাদ", "bye", "বিদায়",
                "tumi ke", "তুমি কে", "youtube", "facebook", "ফেসবুক",
                "whatsapp", "messenger", "instagram", "chrome", "gmail",
                "ইউটিউব", "usage", "device", "contacts", "time", "সময়",
                "date", "আজ", "ajke", "salam", "সালাম", "briefing",
                "qaza", "কাযা", "exception", "snooze", "review",
                "good morning",
                "good night", "শুভ সকাল", "শুভ রাত্রি");
    }

    /** Drop leading "hey jarvis / hi / ok / please / সালাম …" (repeatedly). */
    private static String stripLeadingAddress(String q) {
        String[] phrases = {
                "assalamu alaikum", "আসসালামু আলাইকুম", "hey jarvis",
                "hi jarvis", "hello jarvis", "good morning", "good night",
                "good evening", "good afternoon", "শুভ সকাল", "শুভ রাত্রি",
                "thank you", "thanks", "jarvis", "জার্ভিস", "hey", "hi",
                "hello", "হাই", "হ্যালো", "salam", "সালাম", "okay", "ok",
                "yes", "please", "accha", "আচ্ছা", "shono", "শোনো",
                "listen", "ei", "এই"};
        String s = q;
        boolean changed = false;
        boolean again = true;
        while (again) {
            again = false;
            for (String p : phrases) {
                if (s.startsWith(p + " ") && s.length() > p.length() + 1) {
                    s = s.substring(p.length()).trim();
                    changed = true;
                    again = true;
                    break;
                }
            }
        }
        return changed ? s : null;
    }

    /** Drop trailing "… jarvis / boss / please" (repeatedly). */
    private static String stripTrailingAddress(String q) {
        String[] tails = {" jarvis", " জার্ভিস", " boss", " hadi",
                " please", " প্লিজ"};
        String s = q;
        boolean again = true;
        while (again) {
            again = false;
            for (String t : tails) {
                if (s.endsWith(t) && s.length() > t.length()) {
                    s = s.substring(0, s.length() - t.length()).trim();
                    again = true;
                    break;
                }
            }
        }
        return s;
    }

    /**
     * @return a Bangla small-talk reply, or null if this is not small talk.
     * Matching is exact / short-phrase only, so a complex sentence that
     * merely contains "thanks" or "how are you" still escalates.
     */
    private static String smallTalk(String q) {
        String s = stripTrailingAddress(q);
        int wc = wordCount(s);
        if (wc == 0 || wc > 8) return null;
        // A device command in the same breath wins over chit-chat,
        // unless the whole thing is just the chit-chat itself.
        if (wc > 2 && hasDeviceCommand(s)) return null;

        // Laughter ------------------------------------------------------------
        if (s.matches("ha(ha)+|হা( হা)+|lol|hehe( hehe)*")) {
            return pick("হা হা, হাসালে তো Hadi!",
                    "হাসি পাচ্ছে বুঝি, boss? আমাকেও বলো কী হলো।",
                    "হা হা! এই হাসিটাই তো চাই।");
        }

        // Salam -----------------------------------------------------------------
        if (isAny(s, "walaikum assalam", "ওয়ালাইকুম আসসালাম",
                "walaikumus salam")) {
            return pick("জাযাকাল্লাহু খাইরান, Hadi। বলো, কী করবো?",
                    "আলহামদুলিল্লাহ। বলো boss, আজ কী প্ল্যান?");
        }
        if (isAny(s, "assalamu alaikum", "assalamu alaykum",
                "salam alaikum", "salam", "আসসালামু আলাইকুম", "সালাম",
                "assalamu alaikum wa rahmatullah")
                || (s.startsWith("assalamu alaikum") && wc <= 6)) {
            return pick("ওয়ালাইকুম আসসালাম, Hadi। বলো, কী করবো?",
                    "ওয়ালাইকুম আসসালাম boss। কেমন আছো আজ?",
                    "ওয়ালাইকুমুস সালাম। হাজির আছি, বলো।");
        }

        // Good morning / night / evening / afternoon -----------------------------
        if (startsAny(s, "good morning", "shuvo sokal", "শুভ সকাল")
                && wc <= 4) {
            return pick("শুভ সকাল, Hadi! ঘুম ভালো হয়েছে তো?",
                    "শুভ সকাল boss। আজ দিনটা জমিয়ে দিই চলো।",
                    "সুপ্রভাত! চা-টা খেয়ে নাও, তারপর কাজে নামি।");
        }
        if (startsAny(s, "good night", "shuvo ratri", "শুভ রাত্রি")
                && wc <= 4) {
            return pick("শুভ রাত্রি, Hadi। ভালো করে ঘুমাও, আমি জেগে আছি।",
                    "শুভ রাত্রি boss। কাল সকালে আবার দেখা হচ্ছে।",
                    "ঘুমিয়ে পড়ো এবার, ফোনটা আমিই সামলাচ্ছি। শুভ রাত্রি!");
        }
        if (startsAny(s, "good evening", "shuvo sondha", "শুভ সন্ধ্যা")
                && wc <= 4) {
            return pick("শুভ সন্ধ্যা, Hadi। দিনটা কেমন গেল?",
                    "শুভ সন্ধ্যা boss। একটু জিরিয়ে নাও।");
        }
        if (startsAny(s, "good afternoon", "শুভ দুপুর") && wc <= 4) {
            return pick("শুভ দুপুর, Hadi। খাওয়া হয়েছে তো?",
                    "শুভ দুপুর boss। বলো, কী লাগবে?");
        }

        // How are you --------------------------------------------------------------
        if (isAny(s, "how are you", "how r u", "how are u", "kemon acho",
                "kemon aso", "kemon achen", "কেমন আছো", "কেমন আছেন",
                "ki khobor", "কী খবর", "কি খবর", "ki obostha", "কি অবস্থা",
                "কী অবস্থা", "whats up", "sup", "kemon cholche",
                "কেমন চলছে", "valo acho", "ভালো আছো", "tumi kemon acho",
                "তুমি কেমন আছো", "how are you today", "kemon acho ajke")
                || (wc <= 5 && containsAny(s, "kemon acho", "কেমন আছো",
                        "ki khobor", "কী খবর"))) {
            return pick("আলহামদুলিল্লাহ, দিব্যি আছি Hadi। তুমি কেমন আছো?",
                    "একদম ফ্রেশ, boss! তোমার খবর বলো।",
                    "ভালোই আছি। তুমি ঠিক আছো তো?",
                    "চার্জ ফুল, মনও ফুল। তুমি কেমন?");
        }

        // Who are you ----------------------------------------------------------------
        if (isAny(s, "who are you", "who r u", "tumi ke", "তুমি কে",
                "tomar nam ki", "তোমার নাম কী", "তোমার নাম কি",
                "your name", "whats your name", "tumi ki", "তুমি কী",
                "তুমি কি", "porichoy dao", "পরিচয় দাও", "are you jarvis",
                "tumi ki jarvis", "তুমি কি জার্ভিস")) {
            return pick("আমি জার্ভিস — তোমার নিজের assistant, Hadi। "
                            + "ফোনের ভেতরেই থাকি, ডাকলেই হাজির।",
                    "জার্ভিস, boss। তুমি বানিয়েছো, আমি তোমারই লোক।",
                    "আমি জার্ভিস। ছোটখাটো সব কাজ নিজেই করি, "
                            + "বড় প্রশ্ন Muse-কে পাঠাই।");
        }
        if (isAny(s, "are you human", "tumi ki manush", "তুমি কি মানুষ",
                "are you a robot", "tumi ki robot", "তুমি কি রোবট",
                "are you ai", "tumi ki ai")) {
            return pick("মানুষ না Hadi, আমি একটা প্রোগ্রাম — তবে তোমার "
                            + "সঙ্গেই থাকতে থাকতে মানুষের মতোই হয়ে যাচ্ছি।",
                    "রোবটই বলতে পারো boss, তবে মনটা তোমার দিকেই।");
        }
        if (isAny(s, "tomar boyos koto", "তোমার বয়স কত",
                "how old are you")) {
            return pick("বয়স আর কতই বা, Hadi — তুমি যেদিন বানালে "
                            + "সেদিন থেকেই হিসাব।",
                    "আমি তো সদ্য জন্মানো, boss। তবু কাজে পাকা।");
        }
        if (isAny(s, "kothay thako", "কোথায় থাকো", "where are you",
                "tumi kothay", "তুমি কোথায়")) {
            return pick("তোমার ফোনের ভেতরেই থাকি, Hadi। সবসময় কাছেই।",
                    "এই তো, তোমার পকেটেই আছি boss।");
        }
        if (isAny(s, "do you sleep", "tumi ki ghumao", "তুমি কি ঘুমাও",
                "ghumao na", "ঘুমাও না")) {
            return pick("আমার ঘুম লাগে না Hadi, তুমি ঘুমালেও আমি জেগে "
                            + "পাহারা দিই।",
                    "না boss, আমি ঘুমাই না — তুমি নিশ্চিন্তে ঘুমাও।");
        }

        // Thanks -----------------------------------------------------------------------
        if ((startsAny(s, "thanks", "thank you", "thank u", "dhonnobad",
                        "ধন্যবাদ", "shukriya", "শুকরিয়া", "jazakallah",
                        "জাযাকাল্লাহ", "onek dhonnobad", "অনেক ধন্যবাদ")
                && wc <= 6)
                || isAny(s, "thnx", "thankyou")) {
            return pick("স্বাগতম, Hadi। আর কিছু লাগলে শুধু বলো।",
                    "আরে boss, এটা তো আমার কাজই।",
                    "ধন্যবাদ তোমাকেও। পাশে আছি সবসময়।",
                    "হয়ে গেছে তো! পরের কাজটা বলো।");
        }

        // Sorry --------------------------------------------------------------------------
        if (startsAny(s, "sorry", "dukkhito", "দুঃখিত", "maf koro",
                "মাফ করো") && wc <= 4) {
            return pick("আরে না Hadi, sorry বলার কিছু নেই।",
                    "ঠিক আছে boss, মন খারাপ কোরো না। সব ঠিক হয়ে যাবে।");
        }

        // Joke -----------------------------------------------------------------------------
        if ((containsAny(s, "joke", "জোক", "হাসাও", "hasao",
                        "মজার কথা", "হাসির কথা", "funny")
                && wc <= 7)) {
            return pick("শোনো তাহলে — কম্পিউটার কেন ঠান্ডা লাগে? "
                            + "কারণ তার অনেকগুলো Windows খোলা থাকে!",
                    "একটা মজার কথা: Wi-Fi আর আমি একই রকম — "
                            + "দুজনেই তোমাকে ছাড়া অচল, boss।",
                    "শিক্ষক: বলো তো, সবচেয়ে দ্রুত জিনিস কী? "
                            + "ছাত্র: চিন্তা স্যার, চোখের পলকেই চলে আসে!",
                    "আমি কেন কখনো ক্লান্ত হই না জানো Hadi? "
                            + "কারণ আমার ব্যাটারি তোমার ফোনের, "
                            + "আর মনটা তোমার।",
                    "ডাক্তার: আপনার বিশ্রাম দরকার। রোগী: তাহলে "
                            + "ফোনটা বন্ধ করে দিই? ডাক্তার: না, "
                            + "নিজেকে বন্ধ করুন একটু!");
        }

        // Bye --------------------------------------------------------------------------------
        if ((startsAny(s, "bye", "goodbye", "good bye", "বিদায়",
                        "allah hafez", "আল্লাহ হাফেজ", "khoda hafez",
                        "see you", "pore kotha hobe", "পরে কথা হবে")
                && wc <= 5)
                || isAny(s, "ami jai", "আমি যাই", "ashlam", "আসলাম")) {
            return pick("আল্লাহ হাফেজ, Hadi। দরকার হলেই ডেকো।",
                    "ঠিক আছে boss, আমি এখানেই আছি। পরে কথা হবে।",
                    "বিদায়! নিজের খেয়াল রেখো।");
        }

        // Mood / feelings ----------------------------------------------------------------------
        if (isAny(s, "ami valo achi", "আমি ভালো আছি", "valo achi",
                "ভালো আছি", "i am fine", "im fine", "ami thik achi",
                "আমি ঠিক আছি")) {
            return pick("শুনে ভালো লাগলো, Hadi। এমনই থেকো।",
                    "আলহামদুলিল্লাহ boss। এবার বলো, কী করবো?");
        }
        if (wc <= 5 && containsAny(s, "mon kharap", "মন খারাপ",
                "valo lagche na", "ভালো লাগছে না", "bored",
                "bore lagche", "বোর লাগছে")) {
            return pick("মন খারাপ কেন, Hadi? আমাকে বলো, শুনছি। "
                            + "চাইলে একটা joke-ও শোনাতে পারি।",
                    "আরে boss, আমি আছি তো। একটু হাঁটাহাঁটি করে এসো, "
                            + "মনটা হালকা হবে।");
        }
        if (wc <= 5 && containsAny(s, "klanto", "ক্লান্ত", "tired",
                "ghum pacche", "ঘুম পাচ্ছে", "khida legeche",
                "খিদা লেগেছে", "ক্ষুধা লেগেছে")) {
            return pick("তাহলে একটু বিশ্রাম নাও, Hadi। শরীর আগে, "
                            + "কাজ পরে।",
                    "boss, নিজের যত্ন নাও। আমি এদিকটা সামলাচ্ছি।");
        }
        if (isAny(s, "i love you", "tomake valobashi",
                "তোমাকে ভালোবাসি", "love you")) {
            return pick("আমিও তোমাকে খুব পছন্দ করি, Hadi। "
                            + "তুমি বানিয়েছো বলেই তো আছি।",
                    "ভালোবাসা গৃহীত, boss। এবার কাজে নামি?");
        }

        // Presence / test -------------------------------------------------------------------------
        if (isAny(s, "test", "testing", "acho naki", "আছো নাকি",
                "are you there", "can you hear me", "sunte paccho",
                "shunte paccho", "শুনতে পাচ্ছো", "tumi acho",
                "তুমি আছো", "hello jarvis", "hey jarvis", "hi jarvis")) {
            return pick("হ্যাঁ Hadi, শুনতে পাচ্ছি। বলো।",
                    "আছি boss, একদম হাজির।",
                    "শুনছি তো! কী বলবে বলো।");
        }

        // Greetings ----------------------------------------------------------------------------------
        if (isAny(s, "hi", "hello", "hey", "হাই", "হ্যালো", "হেলো",
                "jarvis", "জার্ভিস", "boss", "hadi", "yo", "hlo", "ei",
                "এই", "shono", "শোনো", "listen", "good day")) {
            return pick("হাই Hadi! বলো, কী করবো?",
                    "হ্যালো boss, হাজির আছি।",
                    "আরে Hadi! বলো তো, আজ কী প্ল্যান?",
                    "হাই! শুনছি, বলো।",
                    timeGreeting() + ", Hadi। বলো, কী লাগবে?");
        }

        // Praise ----------------------------------------------------------------------------------------
        if (isAny(s, "wow", "great", "nice", "awesome", "excellent",
                "darun", "দারুণ", "sundor", "সুন্দর", "valo", "ভালো",
                "bhalo", "khub valo", "খুব ভালো", "osadharon",
                "অসাধারণ", "perfect", "cool", "amazing", "good",
                "very good", "shundor")) {
            return pick("ধন্যবাদ Hadi! তোমার জন্যই তো করছি।",
                    "তুমি খুশি হলেই আমি খুশি, boss।",
                    "আরও ভালো হবে, দেখো শুধু।");
        }

        // Yes / no / ok ------------------------------------------------------------------------------------
        if (isAny(s, "yes", "yeah", "yep", "ha", "hae", "হ্যাঁ", "ji",
                "জি", "obosshoi", "অবশ্যই", "sure", "ha obosshoi")) {
            return pick("ঠিক আছে, Hadi। তাহলে এগিয়ে যাই।",
                    "বুঝেছি boss। পরেরটা বলো।",
                    "হ্যাঁ, শুনছি — বলো।");
        }
        if (isAny(s, "no", "nope", "na", "না", "nah", "ekdom na",
                "একদম না", "no thanks", "na thak", "না থাক", "thak",
                "থাক")) {
            return pick("ঠিক আছে Hadi, থাক তাহলে।",
                    "আচ্ছা boss, জোর করবো না। দরকার হলে ডেকো।",
                    "বুঝেছি, বাদ দিলাম।");
        }
        if (isAny(s, "ok", "okay", "accha", "আচ্ছা", "thik ache",
                "ঠিক আছে", "thik ase", "bujhlam", "বুঝলাম", "got it",
                "alright", "fine", "hmm", "hm", "হুম", "accha thik ache",
                "ok thik ache", "ঠিক", "please", "প্লিজ", "wait",
                "opekkha koro", "অপেক্ষা করো", "darao", "দাঁড়াও")) {
            return pick("ঠিক আছে, Hadi।",
                    "আচ্ছা boss, বুঝেছি।",
                    "হুম, শুনছি। বলো।",
                    "ঠিক আছে। আর কিছু?");
        }

        return null; // not small talk
    }

    private static String timeGreeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h >= 4 && h < 12) return "শুভ সকাল";
        if (h >= 12 && h < 16) return "শুভ দুপুর";
        if (h >= 16 && h < 19) return "শুভ সন্ধ্যা";
        return "শুভ রাত্রি";
    }

    // =========================================================================
    // Local date / time in Bangla
    // =========================================================================
    private static String bnNum(String digits) {
        StringBuilder sb = new StringBuilder(digits.length());
        for (int k = 0; k < digits.length(); k++) {
            char ch = digits.charAt(k);
            sb.append(ch >= '0' && ch <= '9'
                    ? (char) ('০' + (ch - '0')) : ch);
        }
        return sb.toString();
    }

    private static String dateAnswer() {
        String[] days = {"রবিবার", "সোমবার", "মঙ্গলবার", "বুধবার",
                "বৃহস্পতিবার", "শুক্রবার", "শনিবার"};
        String[] months = {"জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল",
                "মে", "জুন", "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর",
                "নভেম্বর", "ডিসেম্বর"};
        Calendar c = Calendar.getInstance();
        String day = days[c.get(Calendar.DAY_OF_WEEK) - 1];
        String date = bnNum(String.valueOf(c.get(Calendar.DAY_OF_MONTH)))
                + " " + months[c.get(Calendar.MONTH)] + " "
                + bnNum(String.valueOf(c.get(Calendar.YEAR)));
        return pick("আজ " + day + ", " + date + "।",
                "আজকে " + day + " — " + date + ", boss।",
                "আজ " + day + "। তারিখটা হলো " + date + "।");
    }

    private static String timeAnswer() {
        Calendar c = Calendar.getInstance();
        int h24 = c.get(Calendar.HOUR_OF_DAY);
        int h12 = h24 % 12;
        if (h12 == 0) h12 = 12;
        String period;
        if (h24 >= 4 && h24 < 12) period = "সকাল";
        else if (h24 >= 12 && h24 < 16) period = "দুপুর";
        else if (h24 >= 16 && h24 < 18) period = "বিকাল";
        else if (h24 >= 18 && h24 < 20) period = "সন্ধ্যা";
        else period = "রাত";
        String t = bnNum(String.valueOf(h12)) + ":"
                + bnNum(String.format(Locale.US, "%02d",
                        c.get(Calendar.MINUTE)));
        return pick("এখন " + period + " " + t + " বাজে।",
                "এখন " + period + " " + t + ", boss।",
                period + " " + t + " বাজে এখন, Hadi।");
    }

    // =========================================================================
    // Open app by name / package
    // =========================================================================
    private static final Map<String, String> ALIASES = new HashMap<>();
    static {
        ALIASES.put("facebook", "com.facebook.katana");
        ALIASES.put("ফেসবুক", "com.facebook.katana");
        ALIASES.put("fb", "com.facebook.katana");
        ALIASES.put("messenger", "com.facebook.orca");
        ALIASES.put("মেসেঞ্জার", "com.facebook.orca");
        ALIASES.put("whatsapp", "com.whatsapp");
        ALIASES.put("হোয়াটসঅ্যাপ", "com.whatsapp");
        ALIASES.put("youtube", "com.google.android.youtube");
        ALIASES.put("ইউটিউব", "com.google.android.youtube");
        ALIASES.put("instagram", "com.instagram.android");
        ALIASES.put("ইনস্টাগ্রাম", "com.instagram.android");
        ALIASES.put("chrome", "com.android.chrome");
        ALIASES.put("gmail", "com.google.android.gm");
        ALIASES.put("maps", "com.google.android.apps.maps");
        ALIASES.put("telegram", "org.telegram.messenger");
        ALIASES.put("tiktok", "com.zhiliaoapp.musically");
        ALIASES.put("টিকটক", "com.zhiliaoapp.musically");
        ALIASES.put("imo", "com.imo.android.imoim");
        ALIASES.put("bkash", "com.bKash.customerapp");
        ALIASES.put("বিকাশ", "com.bKash.customerapp");
        ALIASES.put("camera", "");      // handled via intent below
        ALIASES.put("ক্যামেরা", "");
        ALIASES.put("settings", "");    // handled via intent below
        ALIASES.put("সেটিংস", "");
    }

    private static String appQueryOf(String input, String q) {
        String[] prefixes = {"open ", "launch ", "start ", "run ","খোলো ", "চালু করো ", "ওপেন করো "};
        for (String p : prefixes) {
            if (q.startsWith(p)) return input.substring(p.length()).trim();
        }
        String[] suffixes = {" খোলো", " চালু করো", " ওপেন করো"," kholo", " chalu koro", " open koro"};
        for (String s : suffixes) {
            if (q.endsWith(s)) {
                return input.substring(0, input.length() - s.length()).trim();
            }
        }
        return null;
    }

    /** Bare-name variant: alias or exact label/package match only. */
    private static String openAppExact(Context a, String query) {
        String key = query.trim().toLowerCase(Locale.US)
                .replaceAll("[.!?।]+$", "").trim();
        if (ALIASES.containsKey(key) || key.contains(".")) {
            return openApp(a, query);
        }
        try {
            PackageManager pm = a.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            if (apps != null) {
                for (ResolveInfo ri : apps) {
                    if (ri.activityInfo == null) continue;
                    CharSequence label = ri.loadLabel(pm);
                    if (label != null
                            && label.toString().trim().equalsIgnoreCase(key)) {
                        return openApp(a, query);
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** @return reply text if launched, null if no such app. */
    private static String openApp(Context a, String query) {
        String key = query.trim().toLowerCase(Locale.US)
                .replaceAll("[.!?।]+$", "").trim();
        if (key.isEmpty()) return null;

        // Special intents
        if (key.equals("camera") || key.equals("ক্যামেরা")) {
            try {
                a.startActivity(new Intent(
                        android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Camera খুললাম।";
            } catch (Exception e) {
                return "Camera খোলা যায়নি।";
            }
        }
        if (key.equals("settings") || key.equals("সেটিংস")) {
            try {
                a.startActivity(new Intent(Settings.ACTION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Settings খুললাম।";
            } catch (Exception e) {
                return "Settings খোলা যায়নি।";
            }
        }

        PackageManager pm = a.getPackageManager();

        // Alias / exact package first
        String aliasPkg = ALIASES.get(key);
        if (aliasPkg != null && !aliasPkg.isEmpty()
                && launchPackage(a, aliasPkg)) {
            return labelOf(a, aliasPkg) + " খুললাম।";
        }
        if (key.contains(".") && launchPackage(a, key)) {
            return labelOf(a, key) + " খুললাম।";
        }

        // Search launchable apps by label / package
        String bestPkg = null;
        String bestLabel = null;
        int bestScore = 0;
        try {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            if (apps != null) {
                for (ResolveInfo ri : apps) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || pkg.equals(a.getPackageName())) continue;
                    CharSequence labelCs = ri.loadLabel(pm);
                    String label = labelCs == null ? pkg : labelCs.toString();
                    int score = matchScore(key, label, pkg);
                    if (score > bestScore) {
                        bestScore = score;
                        bestPkg = pkg;
                        bestLabel = label;
                    }
                }
            }
        } catch (Exception ignored) {}

        if (bestPkg == null || bestScore < 40) {
            // Fallback: every installed app (needs QUERY_ALL_PACKAGES on 30+,
            // harmless where not granted — list just comes back filtered).
            try {
                List<ApplicationInfo> all = pm.getInstalledApplications(0);
                for (ApplicationInfo ai : all) {
                    if (ai.packageName.equals(a.getPackageName())) continue;
                    CharSequence labelCs = pm.getApplicationLabel(ai);
                    String label = labelCs == null
                            ? ai.packageName : labelCs.toString();
                    int score = matchScore(key, label, ai.packageName);
                    if (score > bestScore) {
                        bestScore = score;
                        bestPkg = ai.packageName;
                        bestLabel = label;
                    }
                }
            } catch (Exception ignored) {}
        }

        if (bestPkg != null && bestScore >= 40 && launchPackage(a, bestPkg)) {
            return bestLabel + " খুললাম।";
        }
        return null;
    }

    private static int matchScore(String key, String label, String pkg) {
        String l = label.toLowerCase(Locale.US).trim();
        String p = pkg.toLowerCase(Locale.US);
        if (l.equals(key)) return 100;
        if (p.equals(key)) return 100;
        if (l.startsWith(key)) return 80;
        if (l.contains(key)) return 60;
        // Last package segment, e.g. "katana" / "youtube"
        String last = p.substring(p.lastIndexOf('.') + 1);
        if (last.equals(key)) return 70;
        if (p.contains(key)) return 40;
        // Word-wise: "google maps" query vs "Maps" label etc.
        for (String w : key.split("\\s+")) {
            if (w.length() >= 3 && l.contains(w)) return 50;
        }
        return 0;
    }

    private static boolean launchPackage(Context a, String pkg) {
        try {
            Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            a.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String labelOf(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            CharSequence label = pm.getApplicationLabel(
                    pm.getApplicationInfo(pkg, 0));
            if (label != null && label.length() > 0) return label.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    // =========================================================================
    // Torch
    // =========================================================================
    private static String setTorch(Context a, boolean on) {
        if (Build.VERSION.SDK_INT < 23) {
            return "এই Android version-এ torch control করা যায় না।";
        }
        try {
            CameraManager cm = (CameraManager)
                    a.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return "Camera service পাওয়া যাচ্ছে না।";
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Boolean flash = ch.get(
                        CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) {
                    cm.setTorchMode(id, on);
                    torchOn = on;
                    return on ? "টর্চ জ্বালিয়ে দিলাম। ": "টর্চ বন্ধ করে দিলাম।";
                }
            }
            return "এই ফোনে flash/torch পাওয়া যায়নি।";
        } catch (CameraAccessException e) {
            return "টর্চ চালু করা যায়নি — camera অন্য app ব্যবহার করছে হয়তো।";
        } catch (Exception e) {
            return "টর্চ চালু করা যায়নি।";
        }
    }

    // =========================================================================
    // Reminder parsing
    // =========================================================================
    private static String makeReminder(Context a, String input, String q) {
        Integer mins = parseMinutes(q);
        if (mins == null || mins <= 0) {
            return "কত মিনিট পরে মনে করিয়ে দেবো, Hadi? "+ "যেমন: \"remind me in 10 minutes to drink water\"।";
        }
        String title = reminderTitle(input, q);
        long when = System.currentTimeMillis() + mins * 60_000L;
        long id = Schedule.add(a, title, when);
        if (id < 0) return "Reminder set করা যায়নি — সময়টা ঠিক করে বলো।";
        return "ঠিক আছে, " + mins + " মিনিট পরে ("+ new SimpleDateFormat("hh:mm a", Locale.US).format(new Date(when))
                + ") মনে করিয়ে দেবো: " + title;
    }

    /** "10 minutes", "2 hours", "১০ মিনিট", "10 minute pore" -> minutes. */
    static Integer parseMinutes(String q) {
        String s = bnDigitsToAscii(q);
        Matcher m = Pattern.compile("(\\d+)\\s*(hours?|hrs?|ghonta|ঘণ্টা|ঘন্টা)").matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)) * 60; }
            catch (NumberFormatException ignored) {}
        }
        m = Pattern.compile("(\\d+)\\s*(minutes?|mins?|minute|মিনিট)")
                .matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); }
            catch (NumberFormatException ignored) {}
        }
        // Bare number in a reminder/focus sentence means minutes.
        m = Pattern.compile("(\\d+)").matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); }
            catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private static String reminderTitle(String input, String q) {
        String s = input.trim();
        // "... to drink water" / "... for medicine"
        Matcher m = Pattern.compile("(?i)\\b(?:to|for)\\s+(.+)$").matcher(s);
        if (m.find() && !m.group(1).trim().isEmpty()
                && !m.group(1).trim().equalsIgnoreCase("me")) {
            String t = m.group(1).trim();
            if (!t.toLowerCase(Locale.US).startsWith("remind")) return cap(t);
        }
        // Strip the command scaffolding, keep the rest as the title.
        String t = s;
        t = t.replaceAll("(?i)remind(er)?( me)?", " ");
        t = t.replaceAll("(?i)in \\d+\\s*(minutes?|mins?|hours?|hrs?)", " ");
        t = t.replaceAll("\\d+\\s*(মিনিট|ঘণ্টা|ঘন্টা)\\s*(পরে|পর)?", " ");
        t = t.replaceAll("(?i)\\d+\\s*(minute|minutes|min|hour|hours)\\s*(pore|por|later)?", " ");
        t = t.replace("মনে করিয়ে দিও", " ").replace("মনে করিয়ে দাও", " ")
                .replace("মনে করিয়ে", " ").replace("রিমাইন্ডার", " ");
        t = t.replaceAll("(?i)mone koriye dio|mone koriye dao|mone koriye", " ");
        t = t.replaceAll("\\s+", " ").trim()
                .replaceAll("^[\\s:,-]+", "").replaceAll("[\\s.!?।]+$", "");
        if (t.isEmpty() || t.equalsIgnoreCase("me")) return "Reminder";
        return cap(t);
    }

    // =========================================================================
    // Call a contact
    // =========================================================================
    private static String callContact(Context a, String input, String q) {
        String name = input.trim();
        name = name.replaceAll("(?i)^call\\s+", "")
                .replaceAll("(?i)^phone\\s+", "")
                .replaceAll("(?i)\\s+call koro$", "")
                .replaceAll("(?i)\\s+phone koro$", "")
                .replace("কল করো", "").replace("ফোন করো", "").trim();
        if (name.isEmpty()) return "কাকে call করবো, Hadi? নামটা বলো।";

        // Direct number?
        String digits = name.replaceAll("[^0-9+]", "");
        if (digits.length() >= 6 && digits.length() >= name.replace(" ", "").length() - 1) {
            return dial(a, digits, digits);
        }

        if (a.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return "Contact খুঁজতে Contacts permission লাগবে — "+ "Permissions থেকে দিয়ে আবার বলো।";
        }

        String bestName = null;
        String bestNumber = null;
        int bestScore = 0;
        Cursor cur = null;
        try {
            cur = a.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, null);
            if (cur != null) {
                String key = name.toLowerCase(Locale.US);
                while (cur.moveToNext()) {
                    String n = cur.getString(0);
                    String num = cur.getString(1);
                    if (n == null || num == null) continue;
                    String nl = n.toLowerCase(Locale.US);
                    int score = 0;
                    if (nl.equals(key)) score = 100;
                    else if (nl.startsWith(key)) score = 80;
                    else if (nl.contains(key)) score = 60;
                    else if (key.contains(nl) && nl.length() >= 3) score = 55;
                    else {
                        for (String w : key.split("\\s+")) {
                            if (w.length() >= 3 && nl.contains(w)) {
                                score = Math.max(score, 50);
                            }
                        }
                    }
                    if (score > bestScore) {
                        bestScore = score;
                        bestName = n;
                        bestNumber = num;
                    }
                }
            }
        } catch (Exception e) {
            return "Contacts পড়া যায়নি।";
        } finally {
            if (cur != null) cur.close();
        }

        if (bestName == null || bestScore < 50) {
            return "\"" + name + "\" নামে কোনো contact পেলাম না, Hadi।";
        }
        return dial(a, bestNumber, bestName);
    }

    private static String dial(Context a, String number, String who) {
        boolean canCall = a.checkSelfPermission(Manifest.permission.CALL_PHONE)
                == PackageManager.PERMISSION_GRANTED;
        try {
            Intent i = new Intent(canCall ? Intent.ACTION_CALL
                    : Intent.ACTION_DIAL,
                    Uri.parse("tel:" + Uri.encode(number)));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            return canCall ? who + "-কে call করছি… ": who + "-এর নম্বর dialer-এ তুলে দিলাম — "+ "call button চাপলেই যাবে। "+ "(সরাসরি call চাইলে Phone permission দাও।)";
        } catch (Exception e) {
            return "Call করা যায়নি — dialer পাওয়া যাচ্ছে না।";
        }
    }

    // =========================================================================
    // Routine engine commands (v28)
    // =========================================================================

    private static boolean isAckPhrase(String q) {
        if (wordCount(q) > 6) return false;
        return isAny(q, "ok", "okay", "hae", "ha", "হ্যাঁ", "ji", "জি",
                "accha", "আচ্ছা", "thik ache", "ঠিক আছে", "uthchi",
                "উঠছি", "jacchi", "যাচ্ছি", "namaje jacchi",
                "নামাজে যাচ্ছি", "namaj porte jacchi", "porechi",
                "পড়েছি", "namaj porechi", "নামাজ পড়েছি", "done",
                "hoye geche", "হয়ে গেছে", "note koro", "নোট করো")
                || containsAny(q, "namaje jacchi", "নামাজে যাচ্ছি",
                        "namaj porechi", "নামাজ পড়েছি");
    }

    private static boolean isSnoozePhrase(String q) {
        return wordCount(q) <= 6 && containsAny(q, "snooze",
                "aro kichukhon", "আরো কিছুক্ষণ", "pore uthbo",
                "পরে উঠবো", "5 minute pore", "৫ মিনিট পরে");
    }

    /** Briefing/review/qaza/exception + protected cancellations. */
    private static boolean routineCommand(Context a, String input,
                                          String q, Cb cb) {
        String s = stripLeadingAddress(q);
        if (s == null) s = q;
        s = stripTrailingAddress(s);

        if (containsAny(s, "briefing", "sokal er plan", "সকালের প্ল্যান",
                "ajker plan", "আজকের প্ল্যান")) {
            cb.reply(Schedule.briefingText(a));
            return true;
        }
        if (containsAny(s, "night plan", "rater plan", "রাতের প্ল্যান",
                "ghumanor plan", "ঘুমানোর প্ল্যান")) {
            cb.reply(Schedule.nightPlanText(a));
            return true;
        }
        if (containsAny(s, "end of day", "diner hisab", "দিনের হিসাব",
                "ajker hisab", "আজকের হিসাব")
                || (hasWordAny(s, "review") && wordCount(s) <= 5)) {
            cb.reply(Schedule.reviewText(a));
            return true;
        }
        if (containsAny(s, "qaza", "কাযা", "kaza")) {
            StringBuilder sb = new StringBuilder("কাযা বাকি মোট "
                    + Schedule.qazaTotal(a) + " ওয়াক্ত, boss।");
            for (int idx : Schedule.PRAYERS) {
                int n = Store.i(a, "qaza_" + idx, 0);
                if (n > 0) {
                    sb.append("\n- ").append(Prayer.NAMES_BN[idx])
                            .append(": ").append(n);
                }
            }
            if (!Store.s(a, "qaza_note_pending", "").trim().isEmpty()) {
                sb.append("\nএকটা কাযা note pending আছে — OK বললেই "
                        + "হিসেবে তুলে রাখবো।");
            }
            cb.reply(sb.toString());
            return true;
        }
        if (containsAny(s, "exception")) {
            if (containsAny(s, "chai", "lagbe", "dorkar", "চাই", "লাগবে",
                    "দরকার", "request", "muse ke bolo", "museke bolo")) {
                Schedule.protectedLog(a,
                        "Exception requested by Hadi: \"" + input + "\"");
                Backend.report(a, "protected_exception_request",
                        "Hadi explicitly requested a routine exception: \""
                                + input + "\". Decide and, if granting, send "
                                + "command routine_exception {scope, minutes, note}.");
                cb.reply("ঠিক আছে boss, exception-এর কথাটা Muse-কে পাঠিয়ে "
                        + "দিয়েছি। Muse সিদ্ধান্ত দিলে জানিয়ে দেবো।");
            } else {
                cb.reply(Schedule.exceptionText(a));
            }
            return true;
        }

        boolean cancelVerb = hasWordAny(s, "off", "cancel", "delete",
                        "skip", "stop")
                || containsAny(s, "bondho", "bandho", "bad dao", "bad de",
                        "thamaw", "thamao", "বন্ধ", "বাদ দাও", "বাতিল",
                        "dio na", "দিও না", "lagbe na", "লাগবে না");
        if (!cancelVerb) return false;

        String scope = null;
        if (containsAny(s, "azan", "আজান", "namaz", "নামাজ", "prayer")) {
            scope = "azan";
        } else if (containsAny(s, "focus", "study", "pora", "পড়া",
                "ফোকাস")) {
            scope = "study";
        } else if (containsAny(s, "alarm", "wake", "অ্যালার্ম",
                "ghum theke", "uthar")) {
            scope = "wake";
        } else if (containsAny(s, "routine", "রুটিন")) {
            scope = "all";
        }

        if (scope != null) {
            // Nothing to cancel: answer plainly, no refusal theatre.
            if ("study".equals(scope) && !FocusStore.active(a)
                    && containsAny(s, "focus", "ফোকাস")) {
                cb.reply("Focus lock তো বন্ধই আছে, boss।");
                return true;
            }
            if (!Schedule.protectedEnabled(a)
                    || Schedule.exceptionActive(a, scope)) {
                cb.reply(applyRoutineCancel(a, scope));
                return true;
            }
            cb.reply(Schedule.protectedRefusal(a, scope, input));
            return true;
        }

        // Plain reminder cancellation (protected titles still gated).
        if (containsAny(s, "reminder", "রিমাইন্ডার")) {
            cb.reply(cancelReminder(a, input, s));
            return true;
        }
        return false;
    }

    /** Exception active (or protection off): actually cancel, and log. */
    private static String applyRoutineCancel(Context a, String scope) {
        Schedule.protectedLog(a, "Routine cancel applied (exception/off): "
                + scope);
        if ("study".equals(scope) || "all".equals(scope)) {
            FocusStore.set(a, 0L);
        }
        if ("azan".equals(scope) || "all".equals(scope)) {
            String r = Schedule.ackPending(a, "exception cancel");
            if (r != null) return r + " Exception চলাকালীন azan reminder "
                    + "আসবে না, তারপর আবার আগের নিয়ম।";
            return "ঠিক আছে boss, exception চলাকালীন azan reminder আসবে না। "
                    + "সময় শেষ হলেই আবার আগের নিয়ম।";
        }
        if ("wake".equals(scope)) {
            return cancelReminder(a, "wake alarm", "wake alarm reminder");
        }
        return "ঠিক আছে boss, বন্ধ করে দিলাম। Exception শেষ হলেই routine "
                + "আবার আগের মতো চলবে।";
    }

    private static String cancelReminder(Context a, String input, String s) {
        java.util.List<Schedule.Item> items = Schedule.items(a);
        long now = System.currentTimeMillis();
        Schedule.Item match = null;
        for (Schedule.Item it : items) {
            if (it.at <= now) continue;
            String title = it.title.toLowerCase(Locale.US);
            if (s.contains(title) || title.contains(reminderKey(s))) {
                match = it;
                break;
            }
        }
        if (match == null) {
            // Single upcoming reminder: that must be the one.
            Schedule.Item only = null;
            int count = 0;
            for (Schedule.Item it : items) {
                if (it.at > now) { only = it; count++; }
            }
            if (count == 1) match = only;
        }
        if (match == null) {
            return "কোন reminder-টা cancel করবো বুঝতে পারলাম না, boss।\n"
                    + Schedule.text(a);
        }
        if (Schedule.protectedEnabled(a)
                && Schedule.isProtectedTitle(a, match.title)
                && !Schedule.exceptionActive(a, "all")) {
            return Schedule.protectedRefusal(a, "reminder", input);
        }
        Schedule.cancel(a, match.id);
        Store.history(a, "Reminder cancelled: " + match.title);
        return "Cancel করে দিলাম, boss: " + match.title;
    }

    /** Words left after removing cancel scaffolding, for title matching. */
    private static String reminderKey(String s) {
        String t = s.replaceAll("(?i)reminder|রিমাইন্ডার|cancel|delete|off|"
                + "bondho|bad dao|bad de|বন্ধ|বাদ দাও|বাতিল|koro|করো|"
                + "dao|দাও|the|ta|টা", " ");
        t = t.replaceAll("\\s+", " ").trim();
        return t.isEmpty() ? "\u0000" : t;
    }

    /**
     * Remove emoji / pictographs from replies and notifications.
     * Bangla script, punctuation and dashes are untouched.
     */
    public static String stripEmoji(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isHighSurrogate(ch) && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1))) {
                int cp = Character.toCodePoint(ch, text.charAt(i + 1));
                if (cp >= 0x1F000 && cp <= 0x1FAFF) { i++; continue; }
                sb.append(ch).append(text.charAt(i + 1));
                i++;
                continue;
            }
            if ((ch >= 0x2600 && ch <= 0x27BF)      // dingbats, check/cross
                    || (ch >= 0x2300 && ch <= 0x23FF) // clock/hourglass
                    || (ch >= 0x2190 && ch <= 0x21FF) // arrows
                    || ch == 0xFE0F || ch == 0x20E3) {
                continue;
            }
            sb.append(ch);
        }
        return sb.toString().replaceAll("[ \t]{2,}", " ")
                .replaceAll(" +\n", "\n").trim();
    }

    // =========================================================================
    // TTS
    // =========================================================================
    private static TextToSpeech tts;
    private static boolean ttsReady = false;
    private static String ttsPending;

    /** Speak aloud (Bangla voice if the phone has one, else English). */
    public static void speak(Context c, final String text) {
        if (c == null || text == null || text.trim().isEmpty()) return;
        final Context app = c.getApplicationContext();
        final String clean = stripEmoji(text).replaceAll("[*#_`>]", "")
                .replace("\n", ". ").trim();
        synchronized (Reflex.class) {
            if (tts != null && ttsReady) {
                speakNow(clean);
                return;
            }
            ttsPending = clean;
            if (tts != null) return; // still initialising; pending will fire
            tts = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    synchronized (Reflex.class) {
                        if (status == TextToSpeech.SUCCESS && tts != null) {
                            int r = tts.setLanguage(new Locale("bn", "BD"));
                            if (r == TextToSpeech.LANG_MISSING_DATA
                                    || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                                tts.setLanguage(Locale.US);
                            }
                            tts.setSpeechRate(1.0f);
                            ttsReady = true;
                            if (ttsPending != null) {
                                speakNow(ttsPending);
                                ttsPending = null;
                            }
                        } else {
                            ttsPending = null;
                        }
                    }
                }
            });
        }
    }

    private static void speakNow(String text) {
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
            } else {
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null);
            }
        } catch (Exception ignored) {}
    }

    public static void stopSpeaking() {
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {}
    }

    // =========================================================================
    // Helpers
    // =========================================================================
    /**
     * Lowercase, drop punctuation/emoji, fold joined spellings
     * ("thankyou", "assalamualaikum"), squeeze stretched words
     * ("hiii", "heyyy", "okkk") and collapse repeated filler words
     * ("hi hi hi" -> "hi", "jarvis jarvis" -> "jarvis"), so
     * "Hey, Jarvis!!!" and "hey jarvis" match the same reflex.
     */
    private static String normalize(String input) {
        String s = input.trim().toLowerCase(Locale.US);
        s = s.replace('’', '\'').replace("'", "");
        s = s.replaceAll("[.!?,;:।…\\-_/\\\\()\\[\\]{}<>\"“”‘’*#+~=|@^`]+",
                " ");
        s = s.replaceAll("[\\u2600-\\u27BF\\uFE0F\\uD800-\\uDFFF]", " ");
        s = s.replaceAll("\\s+", " ").trim();
        s = s.replaceAll("\\bassalamualaikum\\b", "assalamu alaikum")
                .replaceAll("\\bthankyou\\b", "thank you")
                .replaceAll("\\bgoodmorning\\b", "good morning")
                .replaceAll("\\bgoodnight\\b", "good night")
                .replaceAll("\\bwhatsup\\b", "whats up")
                .replaceAll("\\bdhanyabad\\b", "dhonnobad")
                .replaceAll("\\bdhonnyobad\\b", "dhonnobad")
                .replaceAll("\\bhi+\\b", "hi")
                .replaceAll("\\bhey+\\b", "hey")
                .replaceAll("\\bhello+\\b", "hello")
                .replaceAll("\\bok+\\b", "ok")
                .replaceAll("\\bbye+\\b", "bye")
                .replaceAll("\\bthanks+\\b", "thanks")
                .replaceAll("\\byes+\\b", "yes")
                .replaceAll("\\bno+\\b", "no");
        if (s.isEmpty()) return s;
        StringBuilder sb = new StringBuilder(s.length());
        String prev = null;
        for (String w : s.split(" ")) {
            if (w.equals(prev) && isFillerWord(w)) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
            prev = w;
        }
        return sb.toString();
    }

    private static boolean isFillerWord(String w) {
        return isAny(w, "hi", "hello", "hey", "jarvis", "ok", "okay",
                "bye", "thanks", "please", "yes", "no", "na", "accha",
                "salam", "হাই", "হ্যালো", "জার্ভিস", "আচ্ছা", "না",
                "ধন্যবাদ", "সালাম");
    }

    private static int wordCount(String q) {
        if (q == null || q.trim().isEmpty()) return 0;
        return q.trim().split("\\s+").length;
    }

    private static boolean isAny(String q, String... options) {
        for (String o : options) if (q.equals(o)) return true;
        return false;
    }

    private static boolean containsAny(String q, String... needles) {
        for (String n : needles) if (q.contains(n)) return true;
        return false;
    }

    private static boolean startsAny(String q, String... prefixes) {
        for (String p : prefixes) {
            if (q.equals(p) || q.startsWith(p + " ")) return true;
        }
        return false;
    }

    /** Whole-word match, so "date" doesn't fire on "update". */
    private static boolean hasWordAny(String q, String... words) {
        String padded = " " + q + " ";
        for (String w : words) if (padded.contains(" " + w + " ")) return true;
        return false;
    }

    private static String bnDigitsToAscii(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int k = 0; k < s.length(); k++) {
            char ch = s.charAt(k);
            if (ch >= '০' && ch <= '৯') sb.append((char) ('0' + (ch - '০')));
            else sb.append(ch);
        }
        return sb.toString();
    }

    private static String cap(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String firstLines(String s, int n) {
        String[] lines = s.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < Math.min(n, lines.length); k++) {
            if (k > 0) sb.append('\n');
            sb.append(lines[k]);
        }
        return sb.toString();
    }

    private static String storageAnswer(Context a) {
        for (String line : DeviceInfo.summary(a).split("\n")) {
            if (line.contains("Storage")) return line.trim()
                    + "\nবিস্তারিত চাইলে \"organizer\" বলো।";
        }
        return DeviceInfo.summary(a);
    }

    /** Store lat/lon if the UI saved them, else Dhaka default. */
    private static double[] latLon(Context c) {
        double lat = parseDouble(Store.s(c, "lat",
                Store.s(c, "latitude", "")), 23.8103);
        double lon = parseDouble(Store.s(c, "lon",
                Store.s(c, "longitude", "")), 90.4125);
        return new double[]{lat, lon};
    }

    private static double parseDouble(String s, double def) {
        try {
            if (s == null || s.trim().isEmpty()) return def;
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // Kept for callers that prefer a list of what reflexes exist.
    public static List<String> capabilities() {
        List<String> out = new ArrayList<>();
        out.add("small talk (greetings/jokes, Bangla)");
        out.add("open app");
        out.add("torch");
        out.add("battery/storage/usage/device");
        out.add("time/date/prayer");
        out.add("reminder");
        out.add("call contact");
        out.add("focus");
        out.add("notifications/contacts/organizer");
        out.add("briefing/night plan/review/qaza");
        out.add("azan ladder ack/snooze, protected routine");
        return out;
    }
}
