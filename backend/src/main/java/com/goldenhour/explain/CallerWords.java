package com.goldenhour.explain;

/**
 * What we tell a caller, in the way they wrote to us. Nobody else's details, and someone who reports for another
 * person learns no amounts.
 */
public final class CallerWords {
    private CallerWords() {
    }

    private static String say(Language language, String english, String bangla, String banglish) {
        return switch (language) {
            case ENGLISH -> english;
            case BANGLA -> bangla;
            case BANGLISH -> banglish;
        };
    }

    /** For a caller who is not the owner: the report arrived, and what to do next. */
    public static String received(Language language) {
        return say(language,
                "We have received your report and we are working on it. We can talk about the account only with its "
                        + "owner. Please ask them to contact their bank now, and not to share any code or PIN.",
                "আপনার অভিযোগ আমরা পেয়েছি এবং কাজ করছি। অ্যাকাউন্ট সম্পর্কে আমরা শুধু মালিকের সাথেই কথা বলতে পারি। তাঁকে এখনই "
                        + "ব্যাংকে যোগাযোগ করতে বলুন, এবং কোনো কোড বা পিন কাউকে না দিতে বলুন।",
                "Apnar report amra peyechi ebong kaj korchi. Account niye amra shudhu malik er sathei kotha bolte pari. "
                        + "Take ekhoni bank e jogajog korte bolun, ar kono code ba PIN kauke dite mana korun.");
    }

    public static String moneySafe(Language language, boolean owner, long frozen, long loss) {
        if (!owner) {
            return received(language);
        }
        String all = Words.tk(loss);
        String part = Words.tk(frozen);
        if (frozen >= loss) {
            return say(language,
                    "The whole amount, " + all + ", is now frozen, so it cannot be moved. Please do not share any code "
                            + "or PIN with anyone. We will write again when your case is closed.",
                    "পুরো টাকা, " + all + ", এখন ফ্রিজ করা আছে, কেউ সরাতে পারবে না। কোনো কোড বা পিন কাউকে দেবেন না। আপনার "
                            + "কেস বন্ধ হলে আমরা আবার জানাব।",
                    "Puro taka, " + all + ", ekhon freeze kora ache, keu sorate parbe na. Kono code ba PIN kauke diben "
                            + "na. Case close hole amra abar janabo.");
        }
        return say(language,
                part + " of the " + all + " you reported is now frozen, so it cannot be moved. Please do not share any "
                        + "code or PIN with anyone. We will write again when your case is closed.",
                "আপনার জানানো " + all + " এর মধ্যে " + part + " এখন ফ্রিজ করা আছে। কোনো কোড বা পিন কাউকে দেবেন না। "
                        + "আপনার কেস বন্ধ হলে আমরা আবার জানাব।",
                "Apnar janano " + all + " er moddhe " + part + " ekhon freeze kora ache. Kono code ba PIN kauke diben "
                        + "na. Case close hole amra abar janabo.");
    }

    public static String moneyHeldForNow(Language language, boolean owner, long frozen) {
        if (!owner) {
            return received(language);
        }
        String held = Words.tk(frozen);
        return say(language,
                held + " is held for now. To keep it held, the bank needs your police report (GD copy). Please send it "
                        + "as soon as you can.",
                held + " আপাতত আটকে রাখা হয়েছে। এটি ধরে রাখতে ব্যাংকের আপনার পুলিশ রিপোর্ট (জিডি কপি) লাগবে। যত দ্রুত পারেন "
                        + "পাঠান।",
                held + " apatoto atke rakha hoyeche. Eta dhore rakhte bank er apnar police report (GD copy) lagbe. Joto "
                        + "druto paren pathan.");
    }

    /** story is why we rejected: WRONG_NUMBER, DISPUTE, NOT_FOUND, or anything else. */
    public static String closed(Language language, String outcome, String story, boolean owner, long saved, long loss,
                                boolean heldButNotConfirmed) {
        if (!owner) {
            return say(language,
                    "Thank you for your report. We have finished checking it. We can share the details only with the "
                            + "owner of the account. Please ask them to contact their bank.",
                    "অভিযোগের জন্য ধন্যবাদ। আমরা যাচাই শেষ করেছি। বিস্তারিত শুধু অ্যাকাউন্টের মালিককে জানানো যায়। তাঁকে ব্যাংকে "
                            + "যোগাযোগ করতে বলুন।",
                    "Report er jonno dhonnobad. Amra check shesh korechi. Bistarito shudhu account er malik ke janano "
                            + "jay. Take bank e jogajog korte bolun.");
        }
        String kept = Words.tk(saved);
        String all = Words.tk(loss);
        String rest = Words.tk(loss - saved);
        return switch (outcome) {
            case "RECOVERED" -> say(language,
                    "We found your money and froze all of it: " + kept + ". It cannot be moved. Your bank will tell you "
                            + "how you get it back.",
                    "আমরা আপনার টাকা খুঁজে পেয়েছি এবং পুরোটাই ফ্রিজ করেছি: " + kept + "। এই টাকা আর সরানো যাবে না। কীভাবে "
                            + "ফেরত পাবেন তা আপনার ব্যাংক জানাবে।",
                    "Apnar taka amra khuje peyechi ebong purotai freeze korechi: " + kept + ". Ei taka ar sorano jabe "
                            + "na. Kivabe ferot paben ta apnar bank janabe.");
            case "PARTIAL" -> say(language,
                    "We froze " + kept + " of the " + all + " you reported. The other " + rest + " could not be held for "
                            + "good. Your bank will tell you the next steps. Please also report this to the police.",
                    "আপনার জানানো " + all + " এর মধ্যে আমরা " + kept + " ফ্রিজ করেছি। বাকি " + rest + " স্থায়ীভাবে আটকানো "
                            + "যায়নি। পরের ধাপ আপনার ব্যাংক জানাবে। পুলিশকেও বিষয়টি জানান।",
                    "Apnar janano " + all + " er moddhe amra " + kept + " freeze korechi. Baki " + rest + " permanently "
                            + "atkano jayni. Porer step apnar bank janabe. Police keo janan.");
            case "LOST" -> heldButNotConfirmed ? say(language,
                    "We held your money for a while, but the bank could not make it permanent without a police report "
                            + "that matches its records. Please take a police report to your bank as soon as you can.",
                    "আপনার টাকা কিছু সময় আটকে রাখা হয়েছিল, কিন্তু ব্যাংকের রেকর্ডের সাথে মেলে এমন পুলিশ রিপোর্ট ছাড়া স্থায়ী করা "
                            + "যায়নি। যত দ্রুত পারেন পুলিশ রিপোর্ট নিয়ে ব্যাংকে যান।",
                    "Apnar taka kichu somoy atke rakha hoyechilo, kintu bank er record er sathe mele emon police report "
                            + "chara permanent kora jayni. Joto druto paren police report niye bank e jan.")
                    : say(language,
                    "We are sorry. The money had already been moved or taken out before it could be frozen. Please report "
                            + "this to the police and take the report to your bank.",
                    "আমরা দুঃখিত। ফ্রিজ করার আগেই টাকা সরিয়ে বা তুলে নেওয়া হয়েছিল। পুলিশকে জানান এবং রিপোর্টটি ব্যাংকে দিন।",
                    "Amra dukkhito. Freeze korar agei taka soriye ba tule neoa hoyechilo. Police ke janan ebong report "
                            + "ta bank e din.");
            case "DUPLICATE" -> say(language,
                    "We already have a case for this payment and are working on it. You do not need to report it again.",
                    "এই লেনদেনের জন্য আমাদের আগে থেকেই একটি কেস আছে এবং কাজ চলছে। আবার জানানোর দরকার নেই।",
                    "Ei payment er jonno amader age thekei ekta case ache ebong kaj cholche. Abar janano lagbe na.");
            default -> rejected(language, story);
        };
    }

    private static String rejected(Language language, String story) {
        return switch (story) {
            case "WRONG_NUMBER" -> mistaken(language);
            case "DISPUTE" -> dispute(language);
            case "NOT_FOUND" -> say(language,
                    "We could not find this payment in the bank records, so we could not act. Please check the "
                            + "transaction id and amount, and contact your bank.",
                    "ব্যাংকের রেকর্ডে আমরা এই লেনদেনটি খুঁজে পাইনি, তাই ব্যবস্থা নিতে পারিনি। ট্রানজ্যাকশন আইডি ও টাকার পরিমাণ "
                            + "মিলিয়ে ব্যাংকে যোগাযোগ করুন।",
                    "Bank er record e amra ei payment ta khuje paini, tai kichu korte parini. Transaction ID ar takar "
                            + "poriman miliye bank e jogajog korun.");
            default -> say(language,
                    "We checked this payment in the bank records. They do not show enough to freeze anyone's money, so "
                            + "we did not. If you have more details, please take them to your bank.",
                    "আমরা ব্যাংকের রেকর্ডে লেনদেনটি যাচাই করেছি। কারো টাকা ফ্রিজ করার মতো যথেষ্ট প্রমাণ পাওয়া যায়নি, তাই করা "
                            + "হয়নি। আরও তথ্য থাকলে ব্যাংকে জানান।",
                    "Amra bank er record e payment ta check korechi. Karo taka freeze korar moto jothesto proman paoa "
                            + "jayni, tai kora hoyni. Aro tottho thakle bank e janan.");
        };
    }

    public static String mistaken(Language language) {
        return say(language,
                "Money sent to a wrong number by mistake is not theft, so we cannot freeze it. Please ask your bank to "
                        + "contact the receiver and return it.",
                "ভুল নম্বরে টাকা পাঠানো চুরি নয়, তাই আমরা তা ফ্রিজ করতে পারি না। প্রাপকের সাথে যোগাযোগ করে ফেরত আনার জন্য আপনার "
                        + "ব্যাংকে অনুরোধ করুন।",
                "Vul number e taka pathano churi na, tai amra freeze korte pari na. Receiver er sathe jogajog kore ferot "
                        + "anar jonno apnar bank e onurodh korun.");
    }

    public static String dispute(Language language) {
        return say(language,
                "A disagreement about goods or a service is not theft, so we cannot freeze the payment. Please take it "
                        + "up with the seller, and with your bank if that does not help.",
                "পণ্য বা সেবা নিয়ে বিরোধ চুরি নয়, তাই আমরা পেমেন্টটি ফ্রিজ করতে পারি না। বিক্রেতার সাথে কথা বলুন, কাজ না হলে "
                        + "ব্যাংকে জানান।",
                "Ponno ba service niye jhamela churi na, tai amra payment freeze korte pari na. Seller er sathe kotha "
                        + "bolun, kaj na hole bank e janan.");
    }

    public static String courtOrder(Language language) {
        return say(language,
                "The court must send the order to the bank's legal office. We cannot place or lift a hold from a message, "
                        + "a photo or a letter. For questions about the order, please ask the court.",
                "আদালতকে আদেশটি ব্যাংকের আইন বিভাগে পাঠাতে হবে। কোনো মেসেজ, ছবি বা চিঠির ভিত্তিতে আমরা টাকা আটকাতে বা ছাড়তে "
                        + "পারি না। আদেশ নিয়ে প্রশ্ন থাকলে আদালতে যোগাযোগ করুন।",
                "Adalot ke order ta bank er legal office e pathate hobe. Kono message, chobi ba chithi dekhe amra taka "
                        + "atkate ba charte pari na. Order niye proshno thakle court e jogajog korun.");
    }

    public static String spam(Language language) {
        return say(language,
                "This does not look like a request about your account. If money was taken from you, tell us the amount "
                        + "and the transaction id. Do not share any code or PIN.",
                "এটি আপনার অ্যাকাউন্ট সংক্রান্ত অনুরোধ বলে মনে হচ্ছে না। আপনার টাকা খোয়া গেলে পরিমাণ ও ট্রানজ্যাকশন আইডি জানান। "
                        + "কোনো কোড বা পিন দেবেন না।",
                "Eta apnar account er kono request mone hocche na. Taka khoa gele poriman ar transaction ID janan. Kono "
                        + "code ba PIN diben na.");
    }

    public static String moreDetails(Language language) {
        return say(language,
                "We want to help. Please tell us what happened, how much money, when, and the transaction id if you have "
                        + "it. Never send us your PIN.",
                "আমরা সাহায্য করতে চাই। কী হয়েছে, কত টাকা, কখন, এবং থাকলে ট্রানজ্যাকশন আইডি জানান। আপনার পিন কখনো পাঠাবেন না।",
                "Amra help korte chai. Ki hoyeche, koto taka, kokhon, ar thakle transaction ID janan. Apnar PIN kokhono "
                        + "pathaben na.");
    }

    public static String ownerOnly(Language language) {
        return say(language,
                "We can talk about an account only with its owner. Please ask them to contact their bank. If money is "
                        + "being taken, tell us the transaction id and we will look at it.",
                "অ্যাকাউন্টের তথ্য শুধু মালিককে জানানো যায়। তাঁকে ব্যাংকে যোগাযোগ করতে বলুন। টাকা চুরি হলে ট্রানজ্যাকশন আইডি জানান, "
                        + "আমরা দেখব।",
                "Account er tottho shudhu malik ke janano jay. Take bank e jogajog korte bolun. Taka churi hole "
                        + "transaction ID janan, amra dekhbo.");
    }

    public static String noAnswer(Language language) {
        return say(language,
                "We could not find a clear answer to this in the current rules. Please contact your bank.",
                "বর্তমান নিয়মে আমরা এর পরিষ্কার উত্তর পাইনি। অনুগ্রহ করে আপনার ব্যাংকে যোগাযোগ করুন।",
                "Ekhonkar niyome amra er porishkar uttor paini. Doya kore apnar bank e jogajog korun.");
    }

    /** One line about the caller's own account. */
    public static String balance(Language language, String account, long balance, long held) {
        String id = Words.account(account);
        String english = "Your account " + id + " has a balance of " + Words.tk(balance) + ".";
        String bangla = "আপনার অ্যাকাউন্ট " + id + " এ ব্যালেন্স " + Words.tk(balance) + "।";
        String banglish = "Apnar account " + id + " e balance " + Words.tk(balance) + ".";
        if (held > 0) {
            english += " " + Words.tk(held) + " of it is on hold.";
            bangla += " এর মধ্যে " + Words.tk(held) + " আটকে রাখা আছে।";
            banglish += " Er moddhe " + Words.tk(held) + " atke rakha ache.";
        }
        return say(language, english, bangla, banglish);
    }

    public static String noBalance(Language language) {
        return say(language,
                "We cannot see that balance from here. Please check it in your bank's app or at a branch.",
                "এখান থেকে আমরা ব্যালেন্স দেখতে পাচ্ছি না। আপনার ব্যাংকের অ্যাপে বা শাখায় দেখুন।",
                "Ekhan theke amra balance dekhte pacchi na. Apnar bank er app e ba branch e dekhun.");
    }

    public static String noHold(Language language) {
        return say(language,
                "We found no hold on the account you asked about, so there is nothing for us to release. If your bank "
                        + "shows one, please ask the bank.",
                "আপনার বলা অ্যাকাউন্টে আমরা কোনো আটকে রাখা টাকা পাইনি, তাই ছাড়ার কিছু নেই। ব্যাংকে দেখালে ব্যাংকে জিজ্ঞাসা করুন।",
                "Apnar bola account e amra kono hold paini, tai charar kichu nei. Bank e dekhale bank e jiggesh korun.");
    }

    public static String released(Language language, boolean owner) {
        if (!owner) {
            return finishedForOthers(language);
        }
        return say(language,
                "We have checked your account and released the hold. You can use the money again.",
                "আমরা আপনার অ্যাকাউন্ট যাচাই করে আটকানো টাকা ছেড়ে দিয়েছি। এখন টাকা ব্যবহার করতে পারবেন।",
                "Amra apnar account check kore hold ta chere diyechi. Ekhon taka use korte parben.");
    }

    public static String releaseRefused(Language language, boolean owner) {
        if (!owner) {
            return finishedForOthers(language);
        }
        return say(language,
                "We checked your request and cannot release the hold now. Please take your ID and proof of the payment "
                        + "to your bank.",
                "আমরা আপনার অনুরোধ যাচাই করেছি, এখন টাকা ছাড়া সম্ভব নয়। পরিচয়পত্র ও লেনদেনের প্রমাণ নিয়ে আপনার ব্যাংকে যান।",
                "Amra apnar request check korechi, ekhon taka chara somvob na. ID ar payment er proman niye apnar bank "
                        + "e jan.");
    }

    private static String finishedForOthers(Language language) {
        return say(language,
                "We have finished checking your request. We can share the details only with the owner of the account.",
                "আপনার অনুরোধ যাচাই শেষ হয়েছে। বিস্তারিত শুধু অ্যাকাউন্টের মালিককে জানানো যায়।",
                "Apnar request check shesh. Bistarito shudhu account er malik ke janano jay.");
    }
}
