package com.aresstack.enterpriseai.ui.comic.archfixture.theme;

/** Absichtlicher Verstoß: setzt das Theme, obwohl er nicht in der Schale liegt. Nur für RulesDetectViolationsTest. */
public final class ThemeSwitchedOutsideTheShell {

    public void switchTheme() {
        ThemeStateHolder.setActive(new Object());
        ThemeStateHolder.fireChanged();
    }
}
