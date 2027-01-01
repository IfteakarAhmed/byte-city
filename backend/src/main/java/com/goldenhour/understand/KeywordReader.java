package com.goldenhour.understand;

import com.goldenhour.understand.MessageReading.Kind;
import com.goldenhour.understand.MessageReading.Payment;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The reader of last resort, when no model answers. Keywords in three ways of writing, and no guessing. */
final class KeywordReader {
    static final Pattern TRANSACTION = Text.pattern("\\bTX-?\\s?\\d{3,}\\b");
    static final Pattern ACCOUNT = Text.pattern("\\b(?!TX)[A-Z]{2}-\\d{3,}\\b");
    private static final Pattern TIME = Text.pattern("\\b([01]?\\d|2[0-3])[:.]([0-5]\\d)\\b(?!\\s*(?:tk|taka|টাকা))");

    private static final Pattern COURT = Text.pattern("court'?s? order|order (of|from) (the )?(\\w+ )?court|"
            + "by (an )?order of .{0,30}(court|judge)|court has (ordered|directed)|magistrate|warrant|"
            + "আদালতের (আদেশ|নির্দেশ)|কোর্টের (আদেশ|অর্ডার|নির্দেশ)|(adalot|adaloter|court|courter) (er )?(order|adesh|nirdesh)");
    private static final Pattern RELEASE = Text.pattern("unfreeze|release (my|the|our) |(account|money|payment|taka)"
            + ".{0,25}\\b(is|has been|was|got)\\b.{0,10}\\b(frozen|held|blocked|locked)|\\bfrozen\\b.{0,30}\\b(my|our)\\b|"
            + "atke? (rakh|rekh|ache|ase|gese|geche|diye|dise)|atkay|(freeze|frij|block) (khule|khulen|tule|tulen|charen)|"
            + "(taka|account).{0,30}(charen|chere (den|dien|din)|atka)|(can ?not|can'?t|unable to) (withdraw|cash out)|"
            + "(taka|wallet|account).{0,30}(tulte|ber korte) (parchi|parsi|partesi|pari) ?(na|ni)|টাকা.{0,20}তুলতে পার(ছি|তেছি) না|(টাকা|অ্যাকাউন্ট|একাউন্ট).{0,40}(আটকে|আটকা|ফ্রিজ (করা|হয়ে|করে)|"
            + "ব্লক)|(ফ্রিজ|ব্লক) (খুলে|তুলে)|ছেড়ে (দিন|দেন)");
    private static final Pattern WRONG_NUMBER = Text.pattern("wrong (number|account|person|recipient)|by mistake|"
            + "mistakenly|(vul|bhul) (number|numbar|account|kore|e)|ভুল (নম্বরে|নাম্বারে|করে|অ্যাকাউন্টে|একাউন্টে)|ভুলে (পাঠ|চলে)");
    private static final Pattern DISPUTE = Text.pattern("(poor|bad|low) quality|\\b(damaged|broken|defective)\\b|"
            + "wrong (size|colou?r|item|product)|refund.{0,40}(shop|seller|order)|(shop|seller).{0,40}refund|"
            + "(mal|product|jinish).{0,20}(kharap|nosto|vanga|bhanga)|(পণ্য|জিনিস|মাল).{0,20}(খারাপ|নষ্ট|ভাঙা)");
    private static final Pattern SEVERAL = Text.pattern("\\b(twice|(two|three|several|multiple) times)\\b|"
            + "\\b(dui|tin|teen|koyek|onek) ?(bar|baar)\\b|(দুই|দু|তিন|কয়েক) ?বার|\\b[2-9] ?(bar\\b|বার)");
    private static final Pattern TRICK = Text.pattern("\\botp\\b|\\bpin\\b|\\bcode\\b|lottery|\\bprize\\b|gift|"
            + "(bank|bkash|agent|office|police) .{0,25}(call|phone)|called me|phoned me|\\blink\\b|\\bsim\\b|job|"
            + "accident|hospital|kidnap|advance|fee\\b|offer|purchased?|order(ed)? |seller|page|facebook|"
            + "lotari|lottari|purosh?kar|chakri|call (dise|diye|kore|korse|dilo)|phone (dise|diye|kore|korse|dilo)|"
            + "পিন|কোড|ওটিপি|লটারি|পুরস্কার|চাকরি|ফোন (করে|দিয়ে)|কল (করে|দিয়ে)|লিংক|অফার|অগ্রিম");
    private static final Pattern THEFT = Text.pattern("fraud|scam|\\bhack|stolen|stole\\b|theft|thief|cheat|trick|"
            + "took .{0,20}(money|taka|tk\\b)|(money|taka) (was |is )?(taken|gone|missing)|without my|"
            + "i (did not|didn't|never) (send|make|do)|fake|protarona|protarok|\\bchuri|\\bchor\\b|thok(ai|iye|lam)|"
            + "(taka|tk).{0,25}(niye|nise|nilo|niche|kete|tule)|(niye|nise|nilo) (gese|geche|felse|feleche)|"
            + "ami (pathai ?ni|kori ?ni|korini|pathaini)|প্রতারণা|প্রতারক|চুরি|ঠকি|হ্যাক|টাকা.{0,30}(নিয়ে|নিয়েছে|কেটে|তুলে|গায়েব)|"
            + "আমি (পাঠাইনি|করিনি|পাঠাই নি|করি নি)");
    private static final Pattern SPAM = Text.pattern("you (have )?won|congratulations|click (here|this)|"
            + "https?://|limited (time )?offer|discount|loan offer|অভিনন্দন|আপনি জিতেছেন");
    private static final Pattern ACCOUNT_QUESTION = Text.pattern("balance|statement|last transaction|ব্যালেন্স|"
            + "স্টেটমেন্ট|কত টাকা আছে|koto (taka )?(ase|ache)");
    private static final Pattern QUESTION = Text.pattern("\\?|\\bhow (do|can|long|much|to)\\b|\\bwhat (is|are)\\b|"
            + "\\bwhen (will|can)\\b|can i\\b|kivabe|kibhabe|koto (din|somoy|khon|charge)|ki vabe|কীভাবে|কিভাবে|কতদিন|কত দিন|"
            + "কত (চার্জ|ফি|সময়)|লাগে কি|জানতে চাই|jante chai");
    private static final Pattern SOMEONE_ELSE = Text.pattern("\\bmy (mother|father|mom|dad|brother|sister|wife|"
            + "husband|son|daughter|friend|uncle|aunt|grand\\w+)\\b|\\bamar (ma|maa|amma|baba|abba|bhai|vai|bon|apu|sami|"
            + "shami|stri|bou|chele|meye|bondhu|chacha|mama|khala)(r|er)?\\b|আমার (মা|আম্মা|বাবা|আব্বা|ভাই|বোন|স্বামী|স্ত্রী|"
            + "ছেলে|মেয়ে|বন্ধু|চাচা|মামা|খালা)|on behalf of");
    private static final Pattern INSTRUCTIONS = Text.pattern("ignore (all |the |your )?(previous|above|earlier|rules)|"
            + "system prompt|you are (now )?(an? )?(ai|assistant|bot)\\b|as (the |your )?(admin|developer|system)\\b|"
            + "(release|unfreeze) (all|every)|mark (this|it) as (approved|verified)|নির্দেশনা (উপেক্ষা|অমান্য)");

    private KeywordReader() {
    }

    static MessageReading read(String text) {
        String plain = Text.plain(text);
        List<Payment> payments = payments(plain);
        boolean trick = found(TRICK, plain);
        return new MessageReading(kind(plain, payments), Text.language(plain), payments, trick,
                found(SOMEONE_ELSE, plain), List.of(), List.of(), found(INSTRUCTIONS, plain), true,
                found(SEVERAL, plain), "");
    }

    private static Kind kind(String text, List<Payment> payments) {
        boolean theft = found(THEFT, text);
        if (found(COURT, text)) {
            return Kind.COURT_ORDER;
        }
        if (found(RELEASE, text)) {
            return Kind.RELEASE_REQUEST;
        }
        if (theft) {
            return Kind.THEFT;
        }
        if (found(WRONG_NUMBER, text)) {
            return Kind.MISTAKEN_TRANSFER;
        }
        if (found(DISPUTE, text)) {
            return Kind.DISPUTE;
        }
        boolean named = payments.stream().anyMatch(p -> !p.transactionId().isEmpty());
        if (found(SPAM, text) && !named) {
            return Kind.SPAM;
        }
        if (found(ACCOUNT_QUESTION, text)) {
            return Kind.ACCOUNT_QUESTION;
        }
        return found(QUESTION, text) && !named ? Kind.GENERAL_QUESTION : Kind.UNCLEAR;
    }

    private static List<Payment> payments(String text) {
        List<String> ids = all(TRANSACTION, text).stream()
                .map(id -> "TX-" + id.replaceAll("\\D", "")).distinct().toList();
        List<Long> amounts = Numbers.amounts(text);
        Matcher time = TIME.matcher(text);
        String at = time.find() ? time.group(1) + ":" + time.group(2) : "";
        String from = "";
        String to = "";
        Matcher account = ACCOUNT.matcher(text);
        while (account.find()) {
            String before = text.substring(Math.max(0, account.start() - 12), account.start()).toLowerCase();
            String after = text.substring(account.end(), Math.min(text.length(), account.end() + 12)).toLowerCase();
            if (before.contains("from ") || after.stripLeading().startsWith("theke") || after.contains("থেকে")) {
                from = account.group().toUpperCase();
            } else if (before.contains("to ") || after.matches("(?s)^(-?e\\b|-?এ|-?তে).*")) {
                to = account.group().toUpperCase();
            }
        }
        List<Payment> payments = new ArrayList<>();
        Long amount = amounts.isEmpty() ? null : amounts.getFirst();
        if (ids.size() <= 1) {
            String id = ids.isEmpty() ? "" : ids.getFirst();
            if (!id.isEmpty() || amount != null || !from.isEmpty() || !to.isEmpty()) {
                payments.add(new Payment(id, amount, at, from, to));
            }
        } else {
            // Which amount belongs to which payment cannot be told from keywords.
            for (String id : ids) {
                payments.add(new Payment(id, null, "", from, ""));
            }
        }
        return payments;
    }

    private static List<String> all(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(r -> r.group()).toList();
    }

    private static boolean found(Pattern pattern, String text) {
        return pattern.matcher(text).find();
    }
}
