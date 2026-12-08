//! Static word tables: Banglish (romanized Bangla) -> Bangla script, English loanwords
//! commonly written in Bangla script, and the bundled English word list.

use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

/// Romanized Bangla words whose spelling is irregular for a pure phonetic converter.
pub const BANGLISH: &[(&str, &str)] = &[
    // pronouns / people
    ("ami", "আমি"), ("amra", "আমরা"), ("tumi", "তুমি"), ("tomra", "তোমরা"), ("apni", "আপনি"),
    ("apnara", "আপনারা"), ("tui", "তুই"), ("se", "সে"), ("tara", "তারা"), ("ora", "ওরা"),
    ("eta", "এটা"), ("ota", "ওটা"), ("eita", "এইটা"), ("oita", "ওইটা"), ("ei", "এই"), ("oi", "ওই"),
    ("ke", "কে"), ("ki", "কি"), ("kara", "কারা"), ("keu", "কেউ"), ("kichu", "কিছু"), ("kono", "কোনো"),
    ("sob", "সব"), ("shob", "সব"), ("sobai", "সবাই"), ("nijer", "নিজের"), ("nije", "নিজে"),
    ("amar", "আমার"), ("amader", "আমাদের"), ("tomar", "তোমার"), ("tomader", "তোমাদের"),
    ("apnar", "আপনার"), ("apnader", "আপনাদের"), ("tar", "তার"), ("tader", "তাদের"),
    ("take", "তাকে"), ("amake", "আমাকে"), ("tomake", "তোমাকে"), ("apnake", "আপনাকে"),
    ("bhai", "ভাই"), ("vai", "ভাই"), ("bhaiya", "ভাইয়া"), ("vaiya", "ভাইয়া"), ("apu", "আপু"),
    ("didi", "দিদি"), ("abbu", "আব্বু"), ("ammu", "আম্মু"), ("baba", "বাবা"), ("ma", "মা"),
    ("chele", "ছেলে"), ("meye", "মেয়ে"), ("bondhu", "বন্ধু"), ("bon", "বোন"), ("sir", "স্যার"),
    ("madam", "ম্যাডাম"), ("bhabi", "ভাবি"), ("chacha", "চাচা"), ("mama", "মামা"),
    // questions
    ("kemon", "কেমন"), ("kothay", "কোথায়"), ("kobe", "কবে"), ("kokhon", "কখন"), ("koto", "কত"),
    ("keno", "কেন"), ("kivabe", "কীভাবে"), ("kibhabe", "কীভাবে"), ("kon", "কোন"), ("kar", "কার"),
    ("kake", "কাকে"), ("kemne", "কেমনে"),
    // greetings / courtesy
    ("assalamualaikum", "আসসালামু আলাইকুম"), ("salam", "সালাম"), ("dhonnobad", "ধন্যবাদ"),
    ("thanks", "থ্যাংকস"), ("sorry", "সরি"), ("please", "প্লিজ"), ("shubho", "শুভ"),
    ("shuvo", "শুভ"), ("janmodin", "জন্মদিন"), ("eid", "ঈদ"), ("mubarak", "মোবারক"),
    ("bhadro", "ভদ্র"), ("doya", "দয়া"),
    // adjectives / degree
    ("bhalo", "ভালো"), ("valo", "ভালো"), ("kharap", "খারাপ"), ("sundor", "সুন্দর"), ("boro", "বড়"),
    ("choto", "ছোট"), ("notun", "নতুন"), ("purano", "পুরানো"), ("onek", "অনেক"), ("kom", "কম"),
    ("beshi", "বেশি"), ("besi", "বেশি"), ("ektu", "একটু"), ("ekdom", "একদম"), ("khub", "খুব"),
    ("oshustho", "অসুস্থ"), ("shushtho", "সুস্থ"),
    // time
    ("aj", "আজ"), ("ajke", "আজকে"), ("kal", "কাল"), ("agamikal", "আগামীকাল"), ("porshu", "পরশু"),
    ("porhshu", "পরশু"), ("ekhon", "এখন"), ("tokhon", "তখন"), ("pore", "পরে"), ("age", "আগে"),
    ("sokal", "সকাল"), ("sokale", "সকালে"), ("dupur", "দুপুর"), ("bikel", "বিকেল"), ("bikal", "বিকাল"),
    ("sondha", "সন্ধ্যা"), ("rat", "রাত"), ("raat", "রাত"), ("ratre", "রাতে"), ("din", "দিন"),
    ("shaptaho", "সপ্তাহ"), ("mas", "মাস"), ("bochor", "বছর"), ("minute", "মিনিট"),
    ("ghonta", "ঘণ্টা"), ("ghanta", "ঘণ্টা"), ("tomorrow", "আগামীকাল"), ("today", "আজ"),
    // verbs
    ("ashbo", "আসব"), ("asbo", "আসব"), ("ashbe", "আসবে"), ("asbe", "আসবে"), ("asi", "আসি"),
    ("ashi", "আসি"), ("ashchi", "আসছি"), ("aschi", "আসছি"), ("asen", "আসেন"), ("aso", "আসো"),
    ("esho", "এসো"), ("eso", "এসো"), ("jabo", "যাব"), ("jabe", "যাবে"), ("jai", "যাই"),
    ("jachchi", "যাচ্ছি"), ("jacchi", "যাচ্ছি"), ("jao", "যাও"), ("jaben", "যাবেন"),
    ("korbo", "করব"), ("korbe", "করবে"), ("koro", "করো"), ("kori", "করি"), ("korchi", "করছি"),
    ("korsi", "করছি"), ("korechi", "করেছি"), ("koresi", "করেছি"), ("korte", "করতে"), ("kore", "করে"),
    ("koren", "করেন"), ("korben", "করবেন"), ("hobe", "হবে"), ("hoy", "হয়"), ("hoyeche", "হয়েছে"),
    ("hoise", "হয়েছে"), ("holo", "হলো"), ("hocche", "হচ্ছে"), ("hochche", "হচ্ছে"), ("hote", "হতে"),
    ("dibo", "দিব"), ("dimu", "দিমু"), ("diben", "দিবেন"), ("dio", "দিও"), ("dao", "দাও"),
    ("diye", "দিয়ে"), ("dilam", "দিলাম"), ("diyechi", "দিয়েছি"), ("nibo", "নিব"), ("nebo", "নেব"),
    ("nao", "নাও"), ("niye", "নিয়ে"), ("nilam", "নিলাম"), ("bolbo", "বলব"), ("bolo", "বলো"),
    ("bolchi", "বলছি"), ("bollo", "বলল"), ("bolen", "বলেন"), ("bolechi", "বলেছি"),
    ("dekhbo", "দেখব"), ("dekho", "দেখো"), ("dekhi", "দেখি"), ("dekhechi", "দেখেছি"),
    ("dekhte", "দেখতে"), ("dekha", "দেখা"), ("shunbo", "শুনব"), ("shuno", "শোনো"), ("jani", "জানি"),
    ("jano", "জানো"), ("janen", "জানেন"), ("jante", "জানতে"), ("janabo", "জানাব"),
    ("pathabo", "পাঠাব"), ("pathao", "পাঠাও"), ("pathiye", "পাঠিয়ে"), ("pathay", "পাঠিয়ে"),
    ("pathiyechi", "পাঠিয়েছি"), ("paro", "পারো"), ("pari", "পারি"), ("parbo", "পারব"),
    ("parben", "পারবেন"), ("parchi", "পারছি"), ("pai", "পাই"), ("pabo", "পাব"), ("pelam", "পেলাম"),
    ("peyechi", "পেয়েছি"), ("lagbe", "লাগবে"), ("lage", "লাগে"), ("lagche", "লাগছে"),
    ("chai", "চাই"), ("chacchi", "চাচ্ছি"), ("thak", "থাক"), ("thako", "থাকো"), ("thakbo", "থাকব"),
    ("thaken", "থাকেন"), ("thakbe", "থাকবে"), ("achi", "আছি"), ("acho", "আছো"), ("achen", "আছেন"),
    ("ache", "আছে"), ("achhe", "আছে"), ("chilo", "ছিল"), ("chilam", "ছিলাম"), ("khabo", "খাব"),
    ("khai", "খাই"), ("kheyechi", "খেয়েছি"), ("khaisi", "খেয়েছি"), ("khao", "খাও"),
    ("boshbo", "বসব"), ("boso", "বসো"), ("uthbo", "উঠব"), ("theke", "থেকে"), ("porbo", "পড়ব"),
    ("porchi", "পড়ছি"), ("likhbo", "লিখব"), ("likhchi", "লিখছি"), ("likho", "লিখো"),
    ("holo", "হলো"), ("hoyna", "হয় না"), ("jabona", "যাব না"), ("bujhte", "বুঝতে"), ("bujhi", "বুঝি"),
    ("bujhechi", "বুঝেছি"), ("bhulbo", "ভুলব"), ("bhule", "ভুলে"),
    // particles / negation
    ("na", "না"), ("nai", "নাই"), ("nei", "নেই"), ("noy", "নয়"), ("ha", "হ্যাঁ"), ("haa", "হ্যাঁ"),
    ("haan", "হ্যাঁ"), ("ji", "জি"), ("jii", "জি"), ("thik", "ঠিক"), ("ok", "ওকে"), ("okay", "ওকে"),
    ("accha", "আচ্ছা"), ("achha", "আচ্ছা"),
    // conjunctions
    ("ebong", "এবং"), ("ar", "আর"), ("kintu", "কিন্তু"), ("tobe", "তবে"), ("jodi", "যদি"),
    ("tahole", "তাহলে"), ("karon", "কারণ"), ("tai", "তাই"), ("tobuo", "তবুও"), ("othoba", "অথবা"),
    ("ba", "বা"), ("o", "ও"), ("mane", "মানে"), ("je", "যে"), ("jeno", "যেন"),
    // postpositions / clitics
    ("er", "এর"), ("der", "দের"), ("te", "তে"), ("e", "এ"), ("jonno", "জন্য"), ("janno", "জন্য"),
    ("sathe", "সাথে"), ("shathe", "সাথে"), ("moddhe", "মধ্যে"), ("majhe", "মাঝে"), ("upor", "উপর"),
    ("niche", "নিচে"), ("bhitore", "ভিতরে"), ("baire", "বাইরে"), ("kache", "কাছে"), ("pashe", "পাশে"),
    ("shamne", "সামনে"), ("pichone", "পিছনে"), ("por", "পর"), ("ta", "টা"), ("ti", "টি"),
    ("gulo", "গুলো"), ("guli", "গুলি"), ("khana", "খানা"),
    // nouns
    ("kaj", "কাজ"), ("kotha", "কথা"), ("bari", "বাড়ি"), ("basa", "বাসা"), ("dokan", "দোকান"),
    ("bazar", "বাজার"), ("rasta", "রাস্তা"), ("gari", "গাড়ি"), ("rickshaw", "রিকশা"),
    ("taka", "টাকা"), ("poisha", "পয়সা"), ("khabar", "খাবার"), ("pani", "পানি"), ("bhat", "ভাত"),
    ("ruti", "রুটি"), ("mach", "মাছ"), ("mangsho", "মাংস"), ("nam", "নাম"), ("dam", "দাম"),
    ("kotha", "কথা"), ("khobor", "খবর"), ("shomoy", "সময়"), ("somoy", "সময়"), ("jinis", "জিনিস"),
    ("jor", "জ্বর"), ("dactar", "ডাক্তার"), ("hospital", "হাসপাতাল"), ("oshudh", "ওষুধ"),
    ("nagad", "নগদ"), ("ek", "এক"), ("dui", "দুই"), ("pach", "পাঁচ"), ("choy", "ছয়"),
    ("shat", "সাত"), ("dosh", "দশ"),
];

/// English words that Bangla speakers routinely write in Bangla script.
pub const LOANWORDS: &[(&str, &str)] = &[
    ("office", "অফিস"), ("meeting", "মিটিং"), ("parcel", "পার্সেল"), ("phone", "ফোন"),
    ("mobile", "মোবাইল"), ("call", "কল"), ("charge", "চার্জ"), ("report", "রিপোর্ট"),
    ("number", "নম্বর"), ("message", "মেসেজ"), ("delivery", "ডেলিভারি"), ("order", "অর্ডার"),
    ("product", "প্রোডাক্ট"), ("payment", "পেমেন্ট"), ("bill", "বিল"), ("cash", "ক্যাশ"),
    ("school", "স্কুল"), ("college", "কলেজ"), ("bus", "বাস"), ("laptop", "ল্যাপটপ"),
    ("computer", "কম্পিউটার"), ("internet", "ইন্টারনেট"), ("net", "নেট"), ("wifi", "ওয়াইফাই"),
    ("facebook", "ফেসবুক"), ("whatsapp", "হোয়াটসঅ্যাপ"), ("messenger", "মেসেঞ্জার"),
    ("email", "ইমেইল"), ("mail", "মেইল"), ("link", "লিংক"), ("photo", "ছবি"), ("video", "ভিডিও"),
    ("file", "ফাইল"), ("shift", "শিফট"), ("taxi", "ট্যাক্সি"), ("hotel", "হোটেল"),
];

const EN_COMMON: &str = include_str!("../data/en_common.txt");

pub fn banglish_map() -> &'static HashMap<&'static str, &'static str> {
    static M: OnceLock<HashMap<&'static str, &'static str>> = OnceLock::new();
    M.get_or_init(|| BANGLISH.iter().copied().collect())
}

pub fn loan_map() -> &'static HashMap<&'static str, &'static str> {
    static M: OnceLock<HashMap<&'static str, &'static str>> = OnceLock::new();
    M.get_or_init(|| LOANWORDS.iter().copied().collect())
}

pub fn english_words() -> &'static HashSet<&'static str> {
    static S: OnceLock<HashSet<&'static str>> = OnceLock::new();
    S.get_or_init(|| EN_COMMON.lines().map(|l| l.trim()).filter(|l| !l.is_empty()).collect())
}

/// Words of the English list in frequency order (for prefix suggestions).
pub fn english_ranked() -> &'static Vec<&'static str> {
    static V: OnceLock<Vec<&'static str>> = OnceLock::new();
    V.get_or_init(|| EN_COMMON.lines().map(|l| l.trim()).filter(|l| !l.is_empty()).collect())
}

pub fn is_english_word(w: &str) -> bool {
    english_words().contains(w)
}

pub fn lookup_banglish(w: &str) -> Option<&'static str> {
    banglish_map().get(w).copied()
}

pub fn lookup_loan(w: &str) -> Option<&'static str> {
    loan_map().get(w).copied()
}

/// Bangla-script words from the dictionaries (used to score speech candidates).
pub fn bangla_known_words() -> &'static HashSet<&'static str> {
    static S: OnceLock<HashSet<&'static str>> = OnceLock::new();
    S.get_or_init(|| {
        let mut set: HashSet<&'static str> = HashSet::new();
        for (_, bn) in BANGLISH.iter().chain(LOANWORDS.iter()) {
            for w in bn.split_whitespace() {
                set.insert(w);
            }
        }
        set
    })
}
