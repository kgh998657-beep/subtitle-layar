package id.subtitle.layar;

import com.google.mlkit.nl.translate.TranslateLanguage;

/** Bahasa suara video yang didukung beserta model pengenal suaranya. */
enum Language {
    EN("Inggris", "vosk-model-small-en-us-0.15", TranslateLanguage.ENGLISH),
    JA("Jepang", "vosk-model-small-ja-0.22", TranslateLanguage.JAPANESE),
    ZH("Mandarin", "vosk-model-small-cn-0.22", TranslateLanguage.CHINESE);

    final String label, model, code;

    Language(String label, String model, String code) {
        this.label = label;
        this.model = model;
        this.code = code;
    }

    /** Vosk memberi spasi antar kata; aksara Jepang dan Cina tidak memakainya. */
    String clean(String text) {
        return this == EN ? text.trim() : text.replace(" ", "");
    }

    @Override public String toString() { return label; }
}
