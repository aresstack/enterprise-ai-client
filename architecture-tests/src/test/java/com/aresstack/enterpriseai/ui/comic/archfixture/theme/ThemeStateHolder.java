package com.aresstack.enterpriseai.ui.comic.archfixture.theme;

/**
 * Selbsttest der Theme-Ausnahme: {@code active} ist die benannte Ausnahme, {@code lastOther} ein zweites
 * nicht-finales statisches Feld und muss weiter gemeldet werden. Die Methoden stehen für AskAiTheme.
 */
public final class ThemeStateHolder {

    static Object active;

    static Object lastOther;

    private ThemeStateHolder() {
    }

    public static void setActive(Object theme) {
        active = theme;
        lastOther = theme;
    }

    public static void fireChanged() {
    }
}
