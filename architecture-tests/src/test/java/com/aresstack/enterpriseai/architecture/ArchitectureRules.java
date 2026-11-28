package com.aresstack.enterpriseai.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

/**
 * ArchUnit-Regeln, abgeleitet aus der {@link ModuleRegistry}. Die Regeln sind reine Fabriken, damit
 * {@code ClassBoundaryTest} sie auf die echten Produktionsklassen und {@code RulesDetectViolationsTest}
 * sie auf absichtlich fehlerhafte Fixtures anwenden kann.
 */
final class ArchitectureRules {

    /**
     * JDK-Pakete, die Kernmodule (astu, acropolis, *-api) verwenden dürfen. Alles andere – Swing/AWT,
     * java.net-Verbindungen, java.sql, javax.*, jede Fremdbibliothek – ist im Kern verboten. Eine
     * Erweiterung ist eine Architekturentscheidung (Contract-Commit plus ARCHITECTURE.md).
     */
    static final String[] NEUTRAL_JDK_PACKAGES = {
            "java.lang..", "java.util..", "java.io..", "java.nio..", "java.time..", "java.math..",
            "java.text..", "java.security.."
    };

    /** Einzelne erlaubte Klassen aus sonst gesperrten JDK-Paketen. */
    static final List<String> NEUTRAL_JDK_CLASSES = Arrays.asList(
            "java.net.URI", "java.net.URISyntaxException");

    /**
     * Welche Module eine Fremdbibliothek verwenden dürfen. Adapterpakete selbst (z. B. source.confluence)
     * schützt die Modulmatrix; die Composition Root darf sie instanziieren.
     */
    static Map<Technology, List<String>> confinedTechnologies() {
        Map<Technology, List<String>> confinement = new LinkedHashMap<Technology, List<String>>();
        confinement.put(Technology.SWING, Arrays.asList("exedra", "comic-controls"));
        confinement.put(Technology.LUCENE, Arrays.asList("anagraphai"));
        confinement.put(Technology.ACP_SDK, Arrays.asList("acp-solon-client", "acp-demo-agent", "research-agent-acp"));
        confinement.put(Technology.SOLON, Arrays.asList("acp-solon-client", "acp-demo-agent", "mcp-solon-runtime"));
        confinement.put(Technology.MCP_SDK, Arrays.asList("mcp-solon-runtime"));
        confinement.put(Technology.JWBF, Arrays.asList("source-mediawiki"));
        // Java-WebSocket: KeePassRPC and the WebDriver BiDi transport of the Firefox adapter (vendored WD4J).
        confinement.put(Technology.KEEPASS, Arrays.asList("security-keepassrpc", "browser-firefox"));
        return confinement;
    }

    /**
     * Die einzige benannte Ausnahme der Regel "kein globaler Zustand": das aktive Theme. Es ist Look-and-Feel-Zustand
     * des einen Swing-Prozesses (wie der UIManager); ThemeColor-Konstanten müssen es beim Zeichnen ohne Referenz finden.
     * Nur dieses Feld, per vollem Namen, nicht die Klasse und nicht das Paket: ein zweites nicht-finales static
     * wird weiter gemeldet. Gesetzt wird es nur von der Schale ({@link #themeIsSwitchedOnlyByTheShell}).
     */
    static final String THEME_CLASS = ModuleRegistry.ROOT_PACKAGE + ".ui.comic.theme.AskAiTheme";

    static final java.util.Set<String> ALLOWED_GLOBAL_FIELDS =
            java.util.Collections.singleton(THEME_CLASS + ".active");

    /** Methoden von AskAiTheme, die den prozessweiten Theme-Zustand verändern. */
    static final String[] THEME_STATE_METHODS = {"setActive", "fireChanged", "registerTheme", "registerTokens"};

    private ArchitectureRules() {
    }

    /** Je Modul: keine Klassenabhängigkeit auf ein Modul außerhalb seiner erlaubten Abhängigkeiten. */
    static List<ArchRule> moduleDependencyRules(ModuleRegistry registry) {
        List<ArchRule> rules = new ArrayList<ArchRule>();
        for (ArchitectureModule source : registry.modules()) {
            List<ArchitectureModule> forbidden = registry.forbiddenTargetsOf(source);
            if (forbidden.isEmpty()) {
                continue;
            }
            rules.add(noClasses()
                    .that(source.classes())
                    .should().dependOnClassesThat(ArchitectureModule.classesOf(forbidden))
                    .because(source.name() + " (" + source.kind() + ") darf nur " + source.allowedDependencies()
                            + " sehen")
                    .allowEmptyShould(true));
        }
        return rules;
    }

    /** astu, acropolis und *-api verwenden ausschließlich neutrale JDK-Typen und eigene Projekttypen. */
    static ArchRule coreUsesOnlyNeutralJdk(ModuleRegistry registry) {
        return classes()
                .that(coreClasses(registry))
                .should().onlyDependOnClassesThat(neutralForCore())
                .because("der Kern (astu, acropolis, *-api) darf keine Infrastruktur, kein Swing/AWT und "
                        + "keine Fremdbibliothek kennen")
                .allowEmptyShould(true);
    }

    /** AP24-Tabelle: Kernmodule kennen keine der benannten Technologien. */
    static List<ArchRule> coreTechnologyRules(ModuleRegistry registry) {
        List<ArchRule> rules = new ArrayList<ArchRule>();
        for (Technology technology : Technology.values()) {
            rules.add(noClasses()
                    .that(coreClasses(registry))
                    .should().dependOnClassesThat(technology.predicate())
                    .because("astu, acropolis und *-api dürfen nicht von " + technology.label() + " abhängen")
                    .allowEmptyShould(true));
        }
        return rules;
    }

    /** Lucene nur in anagraphai, ACP SDK nur im ACP-Adapter/Demo-Agent, Solon MCP nur in mcp-solon-runtime ... */
    static List<ArchRule> technologyConfinementRules(ModuleRegistry registry) {
        List<ArchRule> rules = new ArrayList<ArchRule>();
        for (Map.Entry<Technology, List<String>> entry : confinedTechnologies().entrySet()) {
            rules.add(noClasses()
                    .that().resideInAPackage(ModuleRegistry.ROOT_PACKAGE + "..")
                    .and().resideOutsideOfPackages(packagePatterns(registry, entry.getValue()))
                    .should().dependOnClassesThat(entry.getKey().libraryPredicate())
                    .because(entry.getKey().label() + " ist auf " + entry.getValue() + " begrenzt")
                    .allowEmptyShould(true));
        }
        return rules;
    }

    /** Keine globalen Singletons und kein globaler veränderlicher Zustand im Produktionscode. */
    static ArchRule noGlobalSingletonsOrMutableStatics() {
        return noGlobalSingletonsOrMutableStatics(ALLOWED_GLOBAL_FIELDS);
    }

    /** Wie oben, mit einer anderen Menge benannter Ausnahmen (Selbsttest). */
    static ArchRule noGlobalSingletonsOrMutableStatics(java.util.Set<String> allowedFields) {
        return classes()
                .that().resideInAPackage(ModuleRegistry.ROOT_PACKAGE + "..")
                .should(notHoldGlobalState(allowedFields))
                .because("Abhängigkeiten werden über Konstruktoren injiziert; globale Singletons sind verboten")
                .allowEmptyShould(true);
    }

    /**
     * Das Theme setzt nur die Schale: {@code setActive}, {@code fireChanged}, {@code registerTheme} und
     * {@code registerTokens} von AskAiTheme ruft nur {@code exedra} auf (Grundsatz: Konfiguration ist ein Snapshot, den
     * nur die Schale liest und setzt).
     */
    static ArchRule themeIsSwitchedOnlyByTheShell(ModuleRegistry registry, String themeClass, String... methods) {
        DescribedPredicate<com.tngtech.archunit.core.domain.JavaCall<?>> switching = null;
        for (String method : methods) {
            DescribedPredicate<com.tngtech.archunit.core.domain.JavaCall<?>> one =
                    com.tngtech.archunit.core.domain.JavaCall.Predicates.target(
                            com.tngtech.archunit.core.domain.properties.HasName.Predicates.name(method))
                    .and(com.tngtech.archunit.core.domain.JavaCall.Predicates.target(
                            com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner(
                                    com.tngtech.archunit.core.domain.properties.HasName.Predicates.name(themeClass))));
            switching = switching == null ? one : switching.or(one);
        }
        return noClasses()
                .that().resideOutsideOfPackage(registry.module("exedra").packagePattern())
                .and().doNotHaveFullyQualifiedName(themeClass)
                .should().callMethodWhere(switching.as("AskAiTheme." + Arrays.toString(methods)))
                .because("das aktive Theme und seine Tabellen setzt nur die Schale exedra")
                .allowEmptyShould(true);
    }

    /** Programmeinstiege nur in der Composition Root und im separaten Demo-Agent-Prozess. */
    static ArchRule mainMethodsOnlyInCompositionRoot(ModuleRegistry registry) {
        return noMethods()
                .that().haveName("main").and().areStatic()
                .and().areDeclaredInClassesThat().resideInAPackage(ModuleRegistry.ROOT_PACKAGE + "..")
                .and().areDeclaredInClassesThat().resideOutsideOfPackages(packagePatterns(registry,
                        Arrays.asList("exedra", "acp-demo-agent", "research-agent-acp")))
                .should().haveRawParameterTypes(String[].class)
                .because("gestartet wird die Anwendung in der Schale exedra, zusammengesetzt in proasteion:application")
                .allowEmptyShould(true);
    }

    static List<ArchRule> allRules(ModuleRegistry registry) {
        List<ArchRule> rules = new ArrayList<ArchRule>();
        rules.addAll(moduleDependencyRules(registry));
        rules.add(coreUsesOnlyNeutralJdk(registry));
        rules.addAll(coreTechnologyRules(registry));
        rules.addAll(technologyConfinementRules(registry));
        rules.add(noGlobalSingletonsOrMutableStatics());
        rules.add(themeIsSwitchedOnlyByTheShell(registry, THEME_CLASS, THEME_STATE_METHODS));
        rules.add(mainMethodsOnlyInCompositionRoot(registry));
        return rules;
    }

    static List<String> coreModules(ModuleRegistry registry) {
        List<String> names = new ArrayList<String>();
        for (ArchitectureModule module : registry.modules()) {
            if (module.kind().isCore()) {
                names.add(module.name());
            }
        }
        return names;
    }

    /** Klassen der Kernmodule, ohne die in ihnen geschachtelten Adapter (anagraphai liegt in chalcotheca). */
    /** Paketmuster der Module einschließlich der in ihnen geschachtelten Module. */
    static String[] packagePatterns(ModuleRegistry registry, List<String> modules) {
        String[] patterns = new String[modules.size()];
        for (int i = 0; i < patterns.length; i++) {
            patterns[i] = registry.module(modules.get(i)).packagePattern();
        }
        return patterns;
    }

    static DescribedPredicate<JavaClass> coreClasses(ModuleRegistry registry) {
        List<ArchitectureModule> core = new ArrayList<ArchitectureModule>();
        for (String name : coreModules(registry)) {
            core.add(registry.module(name));
        }
        return ArchitectureModule.classesOf(core);
    }

    private static DescribedPredicate<JavaClass> neutralForCore() {
        return new DescribedPredicate<JavaClass>("neutrale JDK-Typen oder Projekttypen") {
            @Override
            public boolean test(JavaClass target) {
                JavaClass type = target.isArray() ? target.getBaseComponentType() : target;
                if (type.isPrimitive()) {
                    return true;
                }
                String packageName = type.getPackageName();
                if (packageName.equals(ModuleRegistry.ROOT_PACKAGE)
                        || packageName.startsWith(ModuleRegistry.ROOT_PACKAGE + ".")) {
                    return true;
                }
                if (NEUTRAL_JDK_CLASSES.contains(type.getName())) {
                    return true;
                }
                for (String pattern : NEUTRAL_JDK_PACKAGES) {
                    String base = pattern.substring(0, pattern.length() - 2);
                    if (packageName.equals(base) || packageName.startsWith(base + ".")) {
                        return true;
                    }
                }
                return false;
            }
        };
    }

    /**
     * Typen, deren Instanzen veränderlich sind, auch wenn das Feld final ist. Private Konstanten dieser
     * Typen (z. B. eine unveränderliche Stoppwortliste) bleiben erlaubt; nicht-private gelten als globaler
     * Zustand, weil jeder Aufrufer sie ändern kann.
     */
    private static boolean isMutableType(JavaClass type) {
        return type.isArray()
                || type.isAssignableTo(java.util.Collection.class)
                || type.isAssignableTo(java.util.Map.class)
                || type.getPackageName().equals("java.util.concurrent.atomic")
                || type.isAssignableTo(StringBuilder.class)
                || type.isAssignableTo(StringBuffer.class);
    }

    private static ArchCondition<JavaClass> notHoldGlobalState(final java.util.Set<String> allowedFields) {
        return new ArchCondition<JavaClass>("keine Singleton-Instanz, kein nicht-finales statisches Feld und kein öffentlich veränderliches statisches Objekt halten") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                for (JavaField field : javaClass.getFields()) {
                    if (!field.getModifiers().contains(JavaModifier.STATIC)
                            || field.getModifiers().contains(JavaModifier.SYNTHETIC)
                            || field.getName().startsWith("$")) {
                        continue;
                    }
                    if (allowedFields.contains(field.getFullName())) {
                        continue;
                    }
                    if (!field.getModifiers().contains(JavaModifier.FINAL)) {
                        events.add(SimpleConditionEvent.violated(field,
                                field.getFullName() + " ist ein nicht-finales statisches Feld (globaler Zustand)"));
                    } else if (!javaClass.isEnum() && field.getRawType().equals(javaClass)) {
                        events.add(SimpleConditionEvent.violated(field,
                                field.getFullName() + " hält eine statische Instanz der eigenen Klasse (Singleton)"));
                    } else if (!field.getModifiers().contains(JavaModifier.PRIVATE) && isMutableType(field.getRawType())) {
                        events.add(SimpleConditionEvent.violated(field,
                                field.getFullName() + " veröffentlicht ein veränderliches Objekt statisch (globaler Zustand)"));
                    }
                }
            }
        };
    }
}
