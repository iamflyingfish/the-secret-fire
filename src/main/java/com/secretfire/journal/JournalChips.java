package com.secretfire.journal;

import com.secretfire.text.Tx;

/**
 * The clickable margin topics of the Engineer's journal. The client sends a language-independent marker;
 * the server classifies it with the canonical wording its keyword lists know. Sending the translated label
 * broke every chip as soon as a language was translated.
 */
public final class JournalChips {
    private static final String[] KEYS = {
            "secretfire.journalui.t031", "secretfire.journalui.t032",
            "secretfire.journalui.t033", "secretfire.journalui.t034"
    };
    private static final String[] CANONICAL = {"Eldur", "Demirci", "Gizli Ateş", "Hedef"};

    private JournalChips() {
    }

    public static String marker(int index) {
        return Tx.m(KEYS[index]);
    }

    /** The wording to classify: a chip marker becomes its canonical topic, anything else stays as typed. */
    public static String canonical(String question) {
        if (question != null) {
            for (int i = 0; i < KEYS.length; i++) {
                if (question.equals(marker(i))) {
                    return CANONICAL[i];
                }
            }
        }
        return question;
    }

    /** Keeps chip markers; strips marker brackets from anything a player typed. */
    public static String sanitize(String question) {
        if (question == null || !canonical(question).equals(question)) {
            return question;
        }
        return question.replace("\u27E6", "").replace("\u27E7", "").replace("\u00A6", "");
    }
}
