# Architektur

Ports-and-Adapters (Hexagonal) mit strikter Richtung von außen nach innen. Die verbindliche Fassung mit allen
Konventionen ist [ARCHITECTURE.md](../ARCHITECTURE.md); diese Seite ist die Einführung dazu.

## Schichten

```
UI / Adapter
     ↓
Application (Use Cases)
     ↓
Domain + Ports (*-api)
```

- **Domain** (`astu`): providerneutrale Werttypen ohne Abhängigkeiten.
- **Ports** (`*-api`): Interfaces plus port-spezifische Request-, Response- und Listener-Typen. Keine
  Implementierung, keine Provider-Typen.
- **Application** (`acropolis`): Use Cases gegen Ports. Kennt keinen Adapter, kein Swing, kein HTTP.
- **Adapter** (`chat-openai`, `embedding-openai`, `anagraphai`, `source-mediawiki`, `source-confluence`,
  `security-keepassrpc`, `acp-solon-client`, `mcp-solon-runtime`): je genau eine technische Integration hinter
  genau einem Port. Technische DTOs, JSON und Fremdbibliotheken bleiben paketintern.
- **UI** (`comic-controls`, `exedra`): Swing/Java2D. `exedra` ist zugleich die einzige Composition Root.

## Modulgraph

```mermaid
flowchart TB
    subgraph root["Composition Root und UI"]
        app["exedra"]
        comic["comic-controls"]
    end
    subgraph adapters["Adapter"]
        chatO["chat-openai"]
        embO["embedding-openai"]
        lucene["anagraphai"]
        wiki["source-mediawiki"]
        conf["source-confluence"]
        keepass["security-keepassrpc"]
        acpS["acp-solon-client"]
        mcpS["mcp-solon-runtime"]
    end
    acropolis["acropolis"]
    subgraph ports["Ports"]
        chatA["chat-api"]
        embA["embedding-api"]
        knowA["chalcotheca"]
        srcA["source-api"]
        secA["adyton"]
        acpA["acp-client-api"]
        mcpA["katagogion"]
    end
    astu["astu"]

    app --> comic
    app --> acropolis
    app --> chatO & embO & lucene & wiki & conf & keepass & acpS & mcpS
    acropolis --> chatA & embA & knowA & srcA & secA & acpA & mcpA
    acropolis --> astu
    chatO --> chatA
    embO --> embA
    lucene --> knowA
    wiki --> srcA
    conf --> srcA
    conf --> secA
    keepass --> secA
    acpS --> acpA
    mcpS --> mcpA
    chatA & embA & knowA & srcA & secA --> astu
```

Nicht gezeichnet: `acp-demo-agent` (Testfixture, hängt von keinem Modul ab, kein Modul hängt davon ab) und
`architecture-tests` (liest nur kompilierte Klassen). `acp-client-api` und `katagogion` dürfen `astu`
sehen, nutzen es aber nicht.

Verbotene Kanten, die die Tests ausdrücklich rot machen:

- `astu → irgendein Modul`
- `*-api → Adapter`, `*-api → acropolis`, `*-api → anderer Port`
- `acropolis → konkreter Adapter`
- `Adapter → anderer Adapter`, `Adapter → acropolis`, `Adapter → exedra`
- jede Abhängigkeit auf `exedra`, `acp-demo-agent` oder `architecture-tests`

## Laufzeitsicht

```mermaid
flowchart LR
    user(["Benutzer"]) --> shell["ChatShellPanel\n(proasteion.exedra.ui.chat)"]
    shell --> binding["RagChatBinding\n(proasteion.exedra.chat)"]
    binding --> rag["RagChatUseCase"]
    rag --> retrieve["RetrieveKnowledgeUseCase"]
    rag --> chat["ChatService"]
    retrieve --> idx[["KnowledgeIndexPort"]]
    retrieve --> emb[["EmbeddingPort"]]
    chat --> cp[["ChatCompletionPort"]]
    idx -.-> lucene["LuceneKnowledgeIndex"]
    emb -.-> embA["OpenAiCompatibleEmbeddingAdapter"]
    cp -.-> chatA["OpenAiCompatibleChatAdapter"]
    chatA --> api["Enterprise-API\n/chat/completions"]
    embA --> api2["Enterprise-API\n/embeddings"]
    chatA -. Token je Anfrage .-> secret["SecretBackedTokenSource\n(proasteion.exedra.security)"]
    secret --> sp[["SecretProvider"]]
    sp -.-> kp["KeePassRpcSecretProvider"]
```

Die gestrichelten Kanten entstehen nur in der Composition Root (`proasteion.application.composition.AdapterAssembly`,
`CompositionRoot`): Dort werden Adapter gebaut und in die Use Cases injiziert. Der Chat-Pfad funktioniert
vollständig ohne RAG, ACP und MCP; RAG legt sich von außen um den `ChatService`, der Agent-Modus ist ein
getrennter Zusatz (siehe [RAG-Datenfluss](rag-datenfluss.md), [ACP](acp.md), [MCP](mcp.md)).

## Grundsätze

- **Konstruktor-Injektion überall**, keine globalen Singletons, kein `ServiceLoader`, kein nicht-finales
  `static`. Konfiguration sind unveränderliche Snapshots, die nur `exedra` aus der Properties-Datei liest.
  **Eine benannte Ausnahme:** das aktive Theme (`AskAiTheme.active`, `comic-controls`). Es ist Look-and-Feel-Zustand
  des einen Swing-Prozesses (wie der `UIManager`); `ThemeColor`-Konstanten müssen es beim Zeichnen ohne Referenz
  finden. Die Regel nennt genau dieses Feld, nicht Klasse oder Paket; ein zweites nicht-finales `static` wird weiter
  gemeldet. Zum Theme-Zustand gehören auch die Zuhörerliste, der `ThemeColor`-Zwischenspeicher und die Verzeichnisse
  `REGISTERED_THEMES` und `EXTRA_TOKENS` (alle `private static final`, deshalb vom Test nicht ausgelöst). Gesetzt
  wird das Theme nur von `exedra` (`setActive`, `fireChanged`, `registerTheme`, `registerTokens`), eine Regel in
  `ClassBoundaryTest` hält das fest.
- **Technische Typen bleiben im Adapter.** Öffentliche Signaturen aller Adapter zeigen keine Bibliotheks- oder
  Transporttypen; Fremdbibliotheken werden mit `implementation` deklariert.
- **Secrets**: `SecretRef` (ein Titel, loggbar) darf durch Konfiguration und Use Cases laufen,
  `SecretMaterial` nicht. Klartext existiert nur im Security-Adapter, im konsumierenden Adapter (Confluence)
  und in den Brücken `proasteion.exedra.security`, immer nur für die Dauer eines Aufrufs, nie in einem Feld, nie in Logs,
  Exceptions, `toString()`, Chat-Historie oder Indizes.
- **Kein Logging-Framework.** Der Kern loggt nicht; Adapter und Composition Root nutzen höchstens
  `java.util.logging`. Die Anwendung schreibt dieses Protokoll in eine rollierende Datei unter
  `<Anwendungsverzeichnis>/logs/` (`AppLogFile`). Konsolenausgabe gibt es nur im Demo-Agenten.
- **Keine Provider-Namen im Kern**, keine Multi-Provider-Abstraktion, keine URL mit fremdem Host, kein
  Modellname und kein Key-Literal im Konstantenpool des Produktionscodes. Modelle und Endpunkte sind
  Konfiguration.
- **Java 8**: `--release 8` auf neueren JDKs, Bytecode-Major 52 in allen Klassendateien, keine Java-9+-APIs.
  CI baut mit JDK 8 und JDK 21.

## Regeln

Die Regeln sind als ArchUnit- und Build-Modell-Tests im Modul `architecture-tests` ausführbar
(`./gradlew :architecture-tests:test`). Jede automatisierte Regel hat ein Gegenbeispiel im Testcode
(`<Modulpaket>.archfixture..`), gegen das sie nachweislich rot wird. Die Tabelle aller Testklassen steht in
ARCHITECTURE.md, Abschnitt "Architekturtests"; eine Übersicht der Regelgruppen:

| Gruppe | Beispiele | Testklassen |
|---|---|---|
| Modulschnitt und Richtung | Registry ↔ `settings.gradle`, erlaubte Kanten auf Klassen- und Gradle-Ebene, ein Basispaket je Modul | `BuildModelTest`, `ClassBoundaryTest`, `ModuleRegistryTest`, `SettingsGradleTest` |
| Technologiegrenzen | Swing nur in UI, Lucene nur in anagraphai, Solon/ACP-SDK/Reactor nur in ihren Adaptern, Positivliste des Kerns | `ClassBoundaryTest`, `UiTechnologyTest` |
| Adapter-Grenzen | keine Bibliothekstypen in öffentlichen Signaturen, keine Bibliothek als `api`, jeder Adapter implementiert ein Interface seines Ports | `AdapterSignatureTest`, `CompositionRootTest`, `ChatBoundaryTest`, `EmbeddingBoundaryTest`, `KnowledgeBoundaryTest`, `SourceBoundaryTest` |
| Strang-Grenzen | Chat-Pfad kennt kein RAG/ACP/MCP; `astu.acropolis.mcp` nur über Use Cases; UI ohne Ports | `RagBoundaryTest`, `AgentModeBoundaryTest`, `McpKnowledgeToolsBoundaryTest`, `ComicUiBoundaryTest` |
| Composition Root | Adapterkonstruktoren nur in `proasteion.exedra.assembly`; `System.getenv`/Preferences/`Properties.load` nur in exedra; kein `ServiceLoader` | `CompositionRootBoundaryTest`, `CompositionRootTest` |
| Secrets und Logging | `SecretMaterial` nur in erlaubten Modulen und nie in Feldern; kein Logging-Framework, keine Konsole | `SecretBoundaryTest`, `LoggingBoundaryTest` |
| Provider-Neutralität | keine Provider-Namen im Kern, keine Hosts/Modelle/Keys im Bytecode, kein `0.0.0.0` | `CoreNamingTest`, `HardcodedConfigurationTest` |
| Testcode und Java 8 | Produktionscode kennt keine Testbibliothek und keine Fixtures; `--release 8` und Bytecode 52 überall | `TestCodeIsolationTest`, `Java8CompatibilityTest` |
| Selbsttests | jede Regel wird gegen ihr Gegenbeispiel rot | `RulesDetectViolationsTest`, `TechnologyRulesDetectViolationsTest`, `ModuleMatrixDetectViolationsTest`, `ExistingRulesDetectViolationsTest` |

Nicht automatisierbar und deshalb Konvention beziehungsweise Review-Gegenstand: Inhalte von Exceptions und
`toString()` (Secrets), Konstruktor-Injektion jenseits der statischen Umgehungen, `System.getProperty` nur für
JVM-Schlüssel, Tests ohne externe Dienste, Gestaltung im Comic-Stil, Java-9+-APIs (fängt `--release 8` beim
Kompilieren ab).

## Neues Modul aufnehmen

1. `include` in `settings.gradle`; `build.gradle` mit Abhängigkeiten nur in erlaubter Richtung.
2. Eintrag in `architecture-tests/src/test/java/.../ModuleRegistry.java` (Name, Basispaket, Rolle, Strang,
   erlaubte Abhängigkeiten). Bei neuer Fremdtechnologie auch `Technology` und
   `ArchitectureRules.confinedTechnologies()`.
3. Zeile in der Modultabelle von ARCHITECTURE.md und in der [Modulübersicht](module.md).
4. Eine neue Wissensquelle (z. B. SharePoint, lokale Dateien) implementiert `source-api`, erbt den
   `KnowledgeSourceContractTest` aus dessen Testfixtures und wird in `AdapterAssembly` gebaut; Kern und
   `acropolis` bleiben unverändert.

Ohne Schritt 2 wird `BuildModelTest.everyGradleModuleIsRegistered` rot.
