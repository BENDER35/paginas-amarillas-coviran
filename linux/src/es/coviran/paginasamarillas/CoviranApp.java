package es.coviran.paginasamarillas;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Páginas Amarillas de la Empresa Covirán.
 *
 * Buscador de tiendas, datos de contacto y personas de referencia de Covirán.
 * Versión Linux/Java. Los datos se leen de data/coviran.json o del recurso
 * embebido en el JAR. El comando "actualizar" refresca las tiendas desde la
 * web pública de Covirán.
 */
public final class CoviranApp {

    static final String VERSION = "1.0.0";
    static final String APP_NAME = "Páginas Amarillas de la Empresa Covirán";
    static final String SHOPS_URL = "https://www.coviran.es/shops";
    static final String ABOUT_URL = "https://www.coviran.es/about";
    static final String UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36 "
            + "paginas-amarillas-coviran/1.0";

    static PrintStream out;
    static PrintStream err;
    static Map<String, String> T;
    static String LANG = "es";

    public static void main(String[] args) {
        out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        err = new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8);
        System.setOut(out);
        System.setErr(err);
        try {
            int code = run(args);
            System.exit(code);
        } catch (Exception e) {
            err.println("ERROR: " + e.getMessage());
            System.exit(1);
        }
    }

    static int run(String[] args) throws Exception {
        Cli cli = Cli.parse(args);
        LANG = cli.lang;
        T = messages(LANG);

        if (cli.help || cli.command == null) {
            printHelp();
            return cli.command == null && !cli.help ? 2 : 0;
        }

        switch (cli.command) {
            case "version":
                out.println(APP_NAME + " · v" + VERSION);
                out.println("Java " + System.getProperty("java.version") + " · " + System.getProperty("os.name"));
                return 0;
            case "help":
                printHelp();
                return 0;
            default:
                break;
        }

        Dataset data = Dataset.load(cli.dataPath);
        switch (cli.command) {
            case "search":
                return cmdSearch(data, cli);
            case "contact":
                return cmdContact(data, cli);
            case "people":
                return cmdPeople(data, cli);
            case "show":
                return cmdShow(data, cli);
            case "provinces":
                return cmdProvinces(data, cli);
            case "stats":
                return cmdStats(data, cli);
            case "export":
                return cmdExport(data, cli);
            case "update":
                return cmdUpdate(data, cli);
            default:
                err.println(T.get("err_unknown_command").replace("{cmd}", cli.command));
                err.println(T.get("usage_hint"));
                return 2;
        }
    }

    /* ------------------------------------------------------------------ */
    /* CLI                                                                */
    /* ------------------------------------------------------------------ */

    static final class Cli {
        String command;
        String lang = System.getenv().getOrDefault("COVIRAN_LANG", "es");
        String dataPath;
        String province;
        String town;
        String output;
        String format = "json";
        String what = "stores";
        int limit = 20;
        boolean json;
        boolean csv;
        boolean all;
        boolean help;
        boolean dryRun;
        final List<String> terms = new ArrayList<>();

        static Cli parse(String[] argv) {
            Cli cli = new Cli();
            for (int i = 0; i < argv.length; i++) {
                String arg = argv[i];
                String value = null;
                int eq = arg.indexOf('=');
                if (arg.startsWith("--") && eq > 0) {
                    value = arg.substring(eq + 1);
                    arg = arg.substring(0, eq);
                }
                switch (arg) {
                    case "--help": case "-h": case "--ayuda": case "--laguntza":
                        cli.help = true;
                        break;
                    case "--lang": case "--idioma": case "--hizkuntza":
                        cli.lang = requireValue(argv, ++i, arg, value);
                        break;
                    case "--data": case "--datos": case "--datuak":
                        cli.dataPath = requireValue(argv, ++i, arg, value);
                        break;
                    case "--province": case "--provincia": case "--probintzia":
                        cli.province = requireValue(argv, ++i, arg, value);
                        break;
                    case "--town": case "--municipio": case "--udalerria":
                        cli.town = requireValue(argv, ++i, arg, value);
                        break;
                    case "--limit": case "--limite": case "--muga":
                        cli.limit = parseInt(requireValue(argv, ++i, arg, value), arg);
                        break;
                    case "--output": case "--salida": case "--irteera":
                        cli.output = requireValue(argv, ++i, arg, value);
                        break;
                    case "--format": case "--formato":
                        cli.format = requireValue(argv, ++i, arg, value).toLowerCase(Locale.ROOT);
                        break;
                    case "--what": case "--que":
                        cli.what = requireValue(argv, ++i, arg, value).toLowerCase(Locale.ROOT);
                        break;
                    case "--json":
                        cli.json = true;
                        break;
                    case "--csv":
                        cli.csv = true;
                        cli.format = "csv";
                        break;
                    case "--all": case "--todo": case "--guztiak":
                        cli.all = true;
                        cli.limit = 0;
                        break;
                    case "--dry-run": case "--simular":
                        cli.dryRun = true;
                        break;
                    default:
                        if (arg.startsWith("-")) {
                            throw new IllegalArgumentException("Opción desconocida: " + arg);
                        }
                        if (cli.command == null) {
                            cli.command = canonicalCommand(arg);
                        } else {
                            cli.terms.add(arg);
                        }
                }
            }
            if (!Set.of("es", "en", "eu", "ast").contains(cli.lang)) {
                throw new IllegalArgumentException("Idioma no válido: " + cli.lang + " (es, en, eu, ast)");
            }
            return cli;
        }

        static String canonicalCommand(String raw) {
            String c = normalize(raw);
            switch (c) {
                case "buscar": case "search": case "bilatu": case "guetar": case "busca":
                    return "search";
                case "contacto": case "contact": case "kontaktua": case "contautu":
                    return "contact";
                case "personas": case "people": case "pertsonak": case "persones":
                    return "people";
                case "ficha": case "show": case "fitxa":
                    return "show";
                case "provincias": case "provinces": case "probintziak": case "provincies":
                    return "provinces";
                case "estadisticas": case "stats": case "estatistikak": case "estadistiques":
                    return "stats";
                case "exportar": case "export": case "esportatu": case "esportar":
                    return "export";
                case "actualizar": case "update": case "eguneratu":
                    return "update";
                case "ayuda": case "help": case "laguntza":
                    return "help";
                case "version": case "bertsioa": case "versión":
                    return "version";
                default:
                    return raw;
            }
        }

        static String requireValue(String[] argv, int index, String option, String inline) {
            if (inline != null) {
                return inline;
            }
            if (index >= argv.length) {
                throw new IllegalArgumentException("Falta un valor para " + option);
            }
            return argv[index];
        }

        static int parseInt(String raw, String option) {
            try {
                return Integer.parseInt(raw);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Valor numérico no válido para " + option + ": " + raw);
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* Dataset                                                            */
    /* ------------------------------------------------------------------ */

    @SuppressWarnings("unchecked")
    static final class Dataset {
        Map<String, Object> root;
        Map<String, Object> meta;
        Map<String, Object> company;
        List<Map<String, Object>> leadership;
        List<Map<String, Object>> platforms;
        List<Map<String, Object>> people;
        List<Map<String, Object>> stores;
        String origin;

        static Dataset load(String explicit) throws IOException {
            List<Path> candidates = new ArrayList<>();
            if (explicit != null) {
                candidates.add(Paths.get(explicit));
            } else {
                String env = System.getenv("COVIRAN_DATA");
                if (env != null && !env.isBlank()) {
                    candidates.add(Paths.get(env));
                }
                candidates.add(Paths.get("data", "coviran.json"));
                candidates.add(Paths.get("..", "data", "coviran.json"));
                try {
                    URI location = CoviranApp.class.getProtectionDomain()
                            .getCodeSource().getLocation().toURI();
                    Path base = Paths.get(location).toAbsolutePath();
                    if (Files.isRegularFile(base)) {
                        base = base.getParent();
                    }
                    candidates.add(base.resolve("data").resolve("coviran.json"));
                    candidates.add(base.resolve("..").resolve("data").resolve("coviran.json").normalize());
                    candidates.add(base.resolve("..").resolve("..").resolve("data").resolve("coviran.json").normalize());
                } catch (Exception ignored) {
                    // Sin ubicación conocida del JAR.
                }
            }
            for (Path candidate : candidates) {
                if (Files.isRegularFile(candidate)) {
                    return fromJson(Files.readString(candidate, StandardCharsets.UTF_8), candidate.toString());
                }
            }
            String embedded = readResource("/coviran.json");
            if (embedded != null) {
                return fromJson(embedded, "recurso embebido en el JAR");
            }
            throw new IOException(
                    T.get("err_data").replace("{paths}", candidates.toString()));
        }

        @SuppressWarnings("unchecked")
        static Dataset fromJson(String text, String origin) {
            Object parsed = Json.parse(text);
            if (!(parsed instanceof Map)) {
                throw new IllegalArgumentException("El fichero de datos no contiene un objeto JSON");
            }
            Dataset d = new Dataset();
            d.root = (Map<String, Object>) parsed;
            d.meta = map(d.root.get("meta"));
            d.company = map(d.root.get("company"));
            d.leadership = listOfMaps(d.root.get("leadership"));
            d.platforms = listOfMaps(d.root.get("platforms"));
            d.people = listOfMaps(d.root.get("people"));
            d.stores = listOfMaps(d.root.get("stores"));
            d.origin = origin;
            return d;
        }

        String version() {
            Object v = meta.get("version");
            return v == null ? VERSION : v.toString();
        }

        int count(String key) {
            Object counts = meta.get("counts");
            if (counts instanceof Map) {
                Object v = ((Map<?, ?>) counts).get(key);
                if (v instanceof Number) {
                    return ((Number) v).intValue();
                }
            }
            return 0;
        }
    }

    static String readResource(String name) {
        try (var stream = CoviranApp.class.getResourceAsStream(name)) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /* ------------------------------------------------------------------ */
    /* Comandos                                                           */
    /* ------------------------------------------------------------------ */

    static int cmdSearch(Dataset data, Cli cli) {
        String query = String.join(" ", cli.terms).trim();
        if (query.isEmpty() && (cli.province == null || cli.province.isBlank())
                && (cli.town == null || cli.town.isBlank())) {
            err.println(T.get("err_missing_query"));
            return 2;
        }
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, Object> store : data.stores) {
            if (!matches(store, query, cli.province, cli.town)) {
                continue;
            }
            results.add(store);
        }
        int total = results.size();
        int limit = cli.all ? 0 : cli.limit;
        List<Map<String, Object>> shown = limit > 0 && total > limit
                ? new ArrayList<>(results.subList(0, limit)) : results;

        if (cli.json || cli.csv) {
            if (cli.csv) {
                printCsv(shown, false);
            } else {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("query", query);
                payload.put("count", shown.size());
                payload.put("total", total);
                payload.put("results", shown);
                out.println(Json.pretty(payload));
            }
            return 0;
        }

        out.println(T.get("results_for").replace("{query}", query)
                + ": " + total + showing(shown.size(), total));
        out.println();
        for (int i = 0; i < shown.size(); i++) {
            printStore(shown.get(i));
            if (i + 1 < shown.size()) {
                out.println();
            }
        }
        if (total > shown.size()) {
            out.println();
            out.println(T.get("more").replace("{n}", String.valueOf(total - shown.size())));
        }
        return 0;
    }

    static int cmdShow(Dataset data, Cli cli) {
        if (cli.terms.isEmpty()) {
            err.println(T.get("err_bad_id"));
            return 2;
        }
        String raw = cli.terms.get(0);
        Map<String, Object> found = null;
        for (Map<String, Object> store : data.stores) {
            if (str(store, "id").equals(raw)) {
                found = store;
                break;
            }
        }
        if (found == null) {
            err.println(T.get("err_not_found").replace("{query}", raw));
            return 1;
        }
        if (cli.json) {
            out.println(Json.pretty(found));
        } else if (cli.csv) {
            printCsv(List.of(found), false);
        } else {
            printStore(found);
            Object brochure = found.get("brochure");
            if (brochure != null && !brochure.toString().isBlank()) {
                out.println("  " + pad(T.get("label_brochure"), 14) + ": " + brochure);
            }
            Object slug = found.get("slug");
            if (slug != null && !slug.toString().isBlank()) {
                out.println("  " + pad(T.get("label_slug"), 14) + ": " + slug);
            }
            Object lat = found.get("lat");
            Object lon = found.get("lon");
            if (lat != null && lon != null) {
                out.println("  " + pad(T.get("label_coords"), 14) + ": " + lat + ", " + lon);
            }
        }
        return 0;
    }

    static int cmdContact(Dataset data, Cli cli) {
        Map<String, Object> company = data.company;
        List<Map<String, Object>> leaders = data.leadership;
        if (cli.json) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("company", company);
            payload.put("leadership", leaders);
            out.println(Json.pretty(payload));
            return 0;
        }
        out.println(T.get("app_title").toUpperCase(Locale.ROOT));
        out.println("=".repeat(Math.min(70, Math.max(40, T.get("app_title").length() + 8))));
        line(T.get("label_company"), str(company, "display_name"));
        line(T.get("label_legal"), str(company, "legal_name"));
        line(T.get("label_nif"), str(company, "nif"));
        line(T.get("label_registry"), str(company, "registry"));
        line(T.get("label_address"), str(company, "address"));
        line(T.get("label_phone"), str(company, "phone"));
        line(T.get("label_email"), str(company, "email"));
        line(T.get("label_privacy"), str(company, "privacy_email"));
        line(T.get("label_web"), str(company, "website"));
        line(T.get("label_web_pt"), str(company, "website_pt"));
        line(T.get("label_founded"), str(company, "founded"));
        line(T.get("label_sector"), str(company, "sector"));
        Object social = company.get("social");
        if (social instanceof Map<?, ?> map) {
            out.println();
            out.println(T.get("label_social") + ":");
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                out.println("  - " + entry.getKey() + ": " + entry.getValue());
            }
        }
        out.println();
        out.println(T.get("contact_people").replace("{n}", String.valueOf(leaders.size())) + ":");
        for (Map<String, Object> person : leaders) {
            out.println("  - " + str(person, "name") + " · " + str(person, "role"));
        }
        out.println();
        out.println(T.get("label_sources") + ":");
        Object sources = company.get("sources");
        if (sources instanceof List<?> list) {
            for (Object source : list) {
                out.println("  - " + source);
            }
        }
        return 0;
    }

    static int cmdPeople(Dataset data, Cli cli) {
        String query = String.join(" ", cli.terms).trim();
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, Object> person : data.people) {
            if (matchesPerson(person, query)) {
                results.add(person);
            }
        }
        int total = results.size();
        int limit = cli.all ? 0 : cli.limit;
        List<Map<String, Object>> shown = limit > 0 && total > limit
                ? new ArrayList<>(results.subList(0, limit)) : results;

        if (cli.json) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("query", query);
            payload.put("count", shown.size());
            payload.put("total", total);
            payload.put("results", shown);
            out.println(Json.pretty(payload));
            return 0;
        }
        if (cli.csv) {
            printPeopleCsv(shown);
            return 0;
        }
        out.println(T.get("people_title") + ": " + total + showing(shown.size(), total));
        out.println();
        for (int i = 0; i < shown.size(); i++) {
            printPerson(shown.get(i));
            if (i + 1 < shown.size()) {
                out.println();
            }
        }
        if (total > shown.size()) {
            out.println();
            out.println(T.get("more").replace("{n}", String.valueOf(total - shown.size())));
        }
        return 0;
    }

    static int cmdProvinces(Dataset data, Cli cli) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Map<String, Object> store : data.stores) {
            counts.merge(str(store, "province"), 1, Integer::sum);
        }
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(counts.entrySet());
        entries.sort((a, b) -> {
            int cmp = Integer.compare(b.getValue(), a.getValue());
            return cmp != 0 ? cmp : a.getKey().compareToIgnoreCase(b.getKey());
        });
        if (cli.json) {
            List<Map<String, Object>> payload = new ArrayList<>();
            for (Map.Entry<String, Integer> entry : entries) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("province", entry.getKey());
                row.put("count", entry.getValue());
                payload.add(row);
            }
            out.println(Json.pretty(payload));
            return 0;
        }
        out.println(T.get("provinces_title") + ": " + entries.size());
        out.println();
        for (Map.Entry<String, Integer> entry : entries) {
            out.printf("%5d  %s%n", entry.getValue(), entry.getKey());
        }
        return 0;
    }

    static int cmdStats(Dataset data, Cli cli) {
        Map<String, Object> counts = map(data.meta.get("counts"));
        if (cli.json) {
            Map<String, Object> payload = new LinkedHashMap<>(data.meta);
            payload.put("data_origin", data.origin);
            out.println(Json.pretty(payload));
            return 0;
        }
        out.println(T.get("app_title") + " · v" + data.version());
        line(T.get("stats_generated"), str(data.meta, "generated_at"));
        line(T.get("stats_source"), str(data.meta, "source"));
        line(T.get("stats_origin"), data.origin);
        line(T.get("stats_stores"), String.valueOf(data.count("stores")));
        line(T.get("stats_provinces"), String.valueOf(data.count("provinces")));
        line(T.get("stats_towns"), String.valueOf(data.count("towns")));
        line(T.get("stats_platforms"), String.valueOf(data.count("platforms")));
        line(T.get("stats_people"), String.valueOf(data.count("people")));
        out.println();
        out.println(T.get("stats_top"));
        Map<String, Integer> provinceCounts = new LinkedHashMap<>();
        for (Map<String, Object> store : data.stores) {
            provinceCounts.merge(str(store, "province"), 1, Integer::sum);
        }
        provinceCounts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(10)
                .forEach(e -> out.printf("  %5d  %s%n", e.getValue(), e.getKey()));
        return 0;
    }

    static int cmdExport(Dataset data, Cli cli) throws IOException {
        String format = cli.csv ? "csv" : cli.format;
        if (!format.equals("json") && !format.equals("csv")) {
            err.println("Formato no válido: " + format + " (json, csv)");
            return 2;
        }
        String output = cli.output;
        if (output == null || output.isBlank()) {
            output = "coviran-export." + format;
        }
        Path path = Paths.get(output);
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        String what = cli.what;
        String content;
        if (what.equals("all") || what.equals("todo")) {
            if (!format.equals("json")) {
                err.println("El formato CSV solo admite --que tiendas o --que personas");
                return 2;
            }
            content = Json.pretty(data.root);
        } else if (what.equals("people") || what.equals("personas")) {
            if (format.equals("csv")) {
                content = peopleCsv(data.people);
            } else {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("count", data.people.size());
                payload.put("people", data.people);
                content = Json.pretty(payload);
            }
        } else if (what.equals("stores") || what.equals("tiendas")) {
            if (format.equals("csv")) {
                content = storesCsv(data.stores);
            } else {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("count", data.stores.size());
                payload.put("stores", data.stores);
                content = Json.pretty(payload);
            }
        } else {
            err.println("Valor no válido para --que: " + what + " (tiendas, personas, todo)");
            return 2;
        }
        Files.writeString(path, content + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        out.println(T.get("export_ok").replace("{path}", path.toAbsolutePath().toString()));
        return 0;
    }

    static int cmdUpdate(Dataset data, Cli cli) throws Exception {
        out.println(T.get("update_start"));
        String html = httpGet(SHOPS_URL);
        List<Map<String, Object>> stores = parseStores(html);
        if (stores.isEmpty()) {
            throw new IOException(T.get("update_fail"));
        }
        Map<String, Object> root = new LinkedHashMap<>(data.root);
        root.put("stores", stores);
        Map<String, Object> meta = new LinkedHashMap<>(data.meta);
        meta.put("generated_at", Instant.now().toString());
        meta.put("source", SHOPS_URL);
        @SuppressWarnings("unchecked")
        Map<String, Object> counts = new LinkedHashMap<>((Map<String, Object>) meta.get("counts"));
        counts.put("stores", stores.size());
        Set<String> provinces = new LinkedHashSet<>();
        Set<String> towns = new LinkedHashSet<>();
        for (Map<String, Object> store : stores) {
            provinces.add(str(store, "province"));
            towns.add(str(store, "province") + "|" + str(store, "town"));
        }
        counts.put("provinces", provinces.size());
        counts.put("towns", towns.size());
        meta.put("counts", counts);
        root.put("meta", meta);

        if (cli.dryRun) {
            out.println(T.get("update_ok").replace("{n}", String.valueOf(stores.size()))
                    .replace("{path}", "(simulación)"));
            return 0;
        }
        String output = cli.output;
        if (output == null || output.isBlank()) {
            output = "coviran-updated.json";
        }
        Path path = Paths.get(output);
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        Files.writeString(path, Json.pretty(root) + System.lineSeparator(), StandardCharsets.UTF_8);
        out.println(T.get("update_ok").replace("{n}", String.valueOf(stores.size()))
                .replace("{path}", path.toAbsolutePath().toString()));
        return 0;
    }

    /* ------------------------------------------------------------------ */
    /* Búsqueda y salida                                                  */
    /* ------------------------------------------------------------------ */

    static boolean matches(Map<String, Object> store, String query, String province, String town) {
        if (province != null && !province.isBlank()
                && !normalize(str(store, "province")).contains(normalize(province))) {
            return false;
        }
        if (town != null && !town.isBlank()
                && !normalize(str(store, "town")).contains(normalize(town))) {
            return false;
        }
        if (query.isBlank()) {
            return true;
        }
        String haystack = normalize(String.join(" ",
                str(store, "name"), str(store, "address"), str(store, "town"),
                str(store, "province"), str(store, "zip"),
                String.join(" ", strList(store.get("phones"))),
                str(store, "email"), str(store, "slug")));
        for (String term : query.trim().split("\\s+")) {
            if (!haystack.contains(normalize(term))) {
                return false;
            }
        }
        return true;
    }

    static boolean matchesPerson(Map<String, Object> person, String query) {
        if (query.isBlank()) {
            return true;
        }
        String haystack = normalize(String.join(" ",
                str(person, "name"), str(person, "role"), str(person, "organization"),
                str(person, "category"), str(person, "phone"), str(person, "email")));
        for (String term : query.trim().split("\\s+")) {
            if (!haystack.contains(normalize(term))) {
                return false;
            }
        }
        return true;
    }

    static void printStore(Map<String, Object> store) {
        out.println("[" + str(store, "id") + "] " + str(store, "name"));
        String address = str(store, "address");
        String zip = str(store, "zip");
        String town = str(store, "town");
        String province = str(store, "province");
        StringBuilder location = new StringBuilder(address);
        if (!zip.isBlank()) {
            location.append(location.length() > 0 ? ", " : "").append(zip);
        }
        if (!town.isBlank()) {
            location.append(location.length() > 0 ? ", " : "").append(town);
        }
        if (!province.isBlank()) {
            location.append(location.length() > 0 ? " (" + province + ")" : province);
        }
        line("  " + T.get("label_address"), location.toString());
        List<String> phones = strList(store.get("phones"));
        if (!phones.isEmpty()) {
            line("  " + T.get("label_phone"), String.join(" / ", phones));
        }
        String email = str(store, "email");
        if (!email.isBlank()) {
            line("  " + T.get("label_email"), email);
        }
        Object lat = store.get("lat");
        Object lon = store.get("lon");
        if (lat != null && lon != null) {
            line("  " + T.get("label_map"),
                    "https://www.google.com/maps?q=" + lat + "," + lon);
        }
    }

    static void printPerson(Map<String, Object> person) {
        out.println("[" + str(person, "name") + "]");
        line("  " + T.get("label_role"), str(person, "role"));
        line("  " + T.get("label_org"), str(person, "organization"));
        line("  " + T.get("label_category"), str(person, "category"));
        if (!str(person, "phone").isBlank()) {
            line("  " + T.get("label_phone"), str(person, "phone"));
        }
        if (!str(person, "email").isBlank()) {
            line("  " + T.get("label_email"), str(person, "email"));
        }
        if (!str(person, "source").isBlank()) {
            line("  " + T.get("label_source"), str(person, "source"));
        }
        if (!str(person, "updated").isBlank()) {
            line("  " + T.get("label_updated"), str(person, "updated"));
        }
    }

    static void line(String label, String value) {
        out.println(label + ": " + value);
    }

    static String showing(int shown, int total) {
        if (shown == total) {
            return "";
        }
        return " (" + T.get("showing").replace("{n}", String.valueOf(shown)) + ")";
    }

    static String pad(String value, int width) {
        if (value.length() >= width) {
            return value;
        }
        return value + " ".repeat(width - value.length());
    }

    static void printCsv(List<Map<String, Object>> rows, boolean people) {
        out.print(people ? peopleCsv(rows) : storesCsv(rows));
    }

    static String storesCsv(List<Map<String, Object>> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("id,name,address,town,province,zip,phones,email,slug,brochure,lat,lon\n");
        for (Map<String, Object> row : rows) {
            sb.append(str(row, "id")).append(',')
                    .append(csv(str(row, "name"))).append(',')
                    .append(csv(str(row, "address"))).append(',')
                    .append(csv(str(row, "town"))).append(',')
                    .append(csv(str(row, "province"))).append(',')
                    .append(csv(str(row, "zip"))).append(',')
                    .append(csv(String.join("; ", strList(row.get("phones"))))).append(',')
                    .append(csv(str(row, "email"))).append(',')
                    .append(csv(str(row, "slug"))).append(',')
                    .append(csv(str(row, "brochure"))).append(',')
                    .append(str(row, "lat")).append(',')
                    .append(str(row, "lon")).append('\n');
        }
        return sb.toString();
    }

    static String peopleCsv(List<Map<String, Object>> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("name,role,organization,category,phone,email,source,updated\n");
        for (Map<String, Object> row : rows) {
            sb.append(csv(str(row, "name"))).append(',')
                    .append(csv(str(row, "role"))).append(',')
                    .append(csv(str(row, "organization"))).append(',')
                    .append(csv(str(row, "category"))).append(',')
                    .append(csv(str(row, "phone"))).append(',')
                    .append(csv(str(row, "email"))).append(',')
                    .append(csv(str(row, "source"))).append(',')
                    .append(csv(str(row, "updated"))).append('\n');
        }
        return sb.toString();
    }

    static void printPeopleCsv(List<Map<String, Object>> rows) {
        out.print(peopleCsv(rows));
    }

    static String csv(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    static String httpGet(String url) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() >= 400) {
            throw new IOException("HTTP " + response.statusCode() + " al acceder a " + url);
        }
        return response.body();
    }

    static List<Map<String, Object>> parseStores(String html) {
        String payload = rscPayload(html);
        int index = payload.indexOf("\"shops\":[");
        if (index < 0) {
            throw new IllegalArgumentException("No se encontró la lista de tiendas en la web");
        }
        int start = index + "\"shops\":".length();
        Object parsed = Json.parsePrefix(payload.substring(start));
        List<Map<String, Object>> stores = new ArrayList<>();
        for (Object item : (List<?>) parsed) {
            Map<String, Object> raw = map(item);
            Map<String, Object> location = map(raw.get("location"));
            List<String> phones = new ArrayList<>();
            for (Object entry : list(raw.get("phone"))) {
                String phone = str(map(entry), "phone");
                if (!phone.isBlank() && !phone.equals("0") && !phones.contains(phone)) {
                    phones.add(phone);
                }
            }
            Map<String, Object> store = new LinkedHashMap<>();
            store.put("id", num(raw.get("id")));
            store.put("name", str(raw, "name").trim());
            store.put("address", str(raw, "address").trim());
            store.put("town", titleCase(str(raw, "town")));
            store.put("province", canonicalProvince(str(raw, "province")));
            store.put("zip", str(raw, "zip_code").trim());
            store.put("phones", phones);
            store.put("email", str(raw, "email").trim());
            store.put("slug", raw.get("slug"));
            store.put("brochure", raw.get("brochure"));
            store.put("lat", location.get("latitude"));
            store.put("lon", location.get("longitude"));
            stores.add(store);
        }
        stores.sort(Comparator.comparing((Map<String, Object> s) -> normalize(str(s, "name")))
                .thenComparingInt(s -> (int) ((Number) s.get("id")).longValue()));
        return stores;
    }

    static String rscPayload(String html) {
        Pattern pattern = Pattern.compile(
                "self\\.__next_f\\.push\\(\\[1,(\"(?:[^\"\\\\]|\\\\.)*\")\\]\\)");
        Matcher matcher = pattern.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            Object decoded = Json.parse(matcher.group(1));
            if (decoded instanceof String s) {
                sb.append(s);
            }
        }
        return sb.toString();
    }

    /* ------------------------------------------------------------------ */
    /* Normalización                                                      */
    /* ------------------------------------------------------------------ */

    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    static final Set<String> SMALL_WORDS = Set.of(
            "de", "del", "la", "las", "los", "y", "e", "el", "en", "a", "al",
            "da", "das", "do", "dos", "di", "du", "van", "von", "der", "den");

    static String titleCase(String value) {
        String clean = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        if (clean.isEmpty() || !clean.equals(clean.toUpperCase(Locale.ROOT))) {
            return clean;
        }
        String[] parts = clean.toLowerCase(Locale.ROOT).split("(?=[\\s\\-/()])|(?<=[\\s\\-/()])");
        StringBuilder sb = new StringBuilder();
        boolean capNext = true;
        for (String part : parts) {
            if (part.isBlank() || part.matches("[\\s\\-/()]+")) {
                sb.append(part);
                capNext = true;
                continue;
            }
            if (capNext) {
                sb.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.substring(1));
                capNext = false;
            } else if (SMALL_WORDS.contains(part)) {
                sb.append(part);
            } else {
                sb.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.substring(1));
            }
        }
        return sb.toString();
    }

    static final Map<String, String> PROVINCE_ALIASES = new LinkedHashMap<>();
    static final List<String> CANONICAL_PROVINCES = List.of(
            "A Coruña", "Álava", "Albacete", "Alicante/Alacant", "Almería", "Asturias",
            "Ávila", "Badajoz", "Barcelona", "Bizkaia", "Burgos", "Cáceres", "Cádiz",
            "Cantabria", "Castellón/Castelló", "Ceuta", "Ciudad Real", "Córdoba",
            "Cuenca", "Girona", "Gipuzkoa", "Granada", "Guadalajara", "Huelva",
            "Huesca", "Jaén", "La Rioja", "Las Palmas", "León", "Lleida", "Lugo",
            "Madrid", "Málaga", "Melilla", "Murcia", "Navarra", "Ourense", "Palencia",
            "Pontevedra", "Salamanca", "Santa Cruz de Tenerife", "Segovia", "Sevilla",
            "Soria", "Tarragona", "Teruel", "Toledo", "Valencia/València", "Valladolid",
            "Zamora", "Zaragoza", "Aveiro", "Beja", "Braga", "Bragança",
            "Castelo Branco", "Coimbra", "Évora", "Faro", "Guarda", "Leiria",
            "Lisboa", "Portalegre", "Porto", "Santarém", "Setúbal",
            "Viana do Castelo", "Vila Real", "Viseu", "Gibraltar", "Bioko Norte");

    static {
        PROVINCE_ALIASES.put("ARABA/ALAVA", "Álava");
        PROVINCE_ALIASES.put("ALAVA", "Álava");
        PROVINCE_ALIASES.put("ALICANTE", "Alicante/Alacant");
        PROVINCE_ALIASES.put("ASTURIAS (PRINCIPADO DE)", "Asturias");
        PROVINCE_ALIASES.put("BIZKAIA - VIZCAYA", "Bizkaia");
        PROVINCE_ALIASES.put("VIZCAYA", "Bizkaia");
        PROVINCE_ALIASES.put("CASTELLON", "Castellón/Castelló");
        PROVINCE_ALIASES.put("CASTELLON / CASTELLO", "Castellón/Castelló");
        PROVINCE_ALIASES.put("CORUNA (A)", "A Coruña");
        PROVINCE_ALIASES.put("A CORUNA", "A Coruña");
        PROVINCE_ALIASES.put("CORUNA, A", "A Coruña");
        PROVINCE_ALIASES.put("GIPUZKOA / GUIPUZCOA", "Gipuzkoa");
        PROVINCE_ALIASES.put("GUIPUZCOA", "Gipuzkoa");
        PROVINCE_ALIASES.put("LA RIOJA", "La Rioja");
        PROVINCE_ALIASES.put("VALENCIA", "Valencia/València");
        PROVINCE_ALIASES.put("VALENCIA/VALENCIA", "Valencia/València");
    }

    static String stripAccents(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    static String canonicalProvince(String value) {
        String key = stripAccents(value).toUpperCase(Locale.ROOT)
                .replaceAll("\\s+", " ").trim();
        String alias = PROVINCE_ALIASES.get(key);
        if (alias != null) {
            return alias;
        }
        for (String province : CANONICAL_PROVINCES) {
            if (normalize(province).equals(normalize(value))) {
                return province;
            }
        }
        return titleCase(value);
    }

    /* ------------------------------------------------------------------ */
    /* Utilidades de mapas                                                */
    /* ------------------------------------------------------------------ */

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> listOfMaps(Object value) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map) {
                    result.add((Map<String, Object>) item);
                }
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    static List<?> list(Object value) {
        return value instanceof List ? (List<Object>) value : Collections.emptyList();
    }

    static String str(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? "" : value.toString();
    }

    static List<String> strList(Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    result.add(item.toString());
                }
            }
        }
        return result;
    }

    static Object num(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        return value;
    }

    /* ------------------------------------------------------------------ */
    /* Mensajes                                                           */
    /* ------------------------------------------------------------------ */

    static Map<String, String> messages(String lang) {
        Map<String, String> m = new LinkedHashMap<>();
        if (lang.equals("en")) {
            m.put("app_title", "Covirán Yellow Pages");
            m.put("help_title", "Covirán Yellow Pages · contact data and reference people");
            m.put("help_usage", "Usage: paginas-amarillas-coviran <command> [text] [options]");
            m.put("help_commands", "Commands");
            m.put("help_options", "Options");
            m.put("help_examples", "Examples");
            m.put("cmd_search", "search <text>        Search stores by name, address, town, phone...");
            m.put("cmd_contact", "contact             Company contact data and board");
            m.put("cmd_people", "people [text]       Search reference people");
            m.put("cmd_show", "show <id>           Show a store by ID");
            m.put("cmd_provinces", "provinces           Stores per province");
            m.put("cmd_stats", "stats               Dataset statistics");
            m.put("cmd_export", "export              Export to JSON or CSV");
            m.put("cmd_update", "update              Refresh stores from coviran.es");
            m.put("cmd_help", "help                This help");
            m.put("cmd_version", "version             Version");
            m.put("opt_lang", "--lang es|en|eu|ast  Interface language");
            m.put("opt_data", "--data <file>        Alternative JSON dataset");
            m.put("opt_json", "--json               JSON output");
            m.put("opt_csv", "--csv                CSV output");
            m.put("opt_limit", "--limit <n>          Maximum results (0 = all)");
            m.put("opt_province", "--province <name>    Filter by province");
            m.put("opt_town", "--town <name>        Filter by town");
            m.put("opt_output", "--output <file>      Output file for export/update");
            m.put("opt_format", "--format json|csv    Export format");
            m.put("opt_what", "--what stores|people|all  What to export");
            m.put("label_id", "ID");
            m.put("label_name", "Name");
            m.put("label_address", "Address");
            m.put("label_town", "Town");
            m.put("label_province", "Province");
            m.put("label_zip", "Postcode");
            m.put("label_phone", "Phone");
            m.put("label_email", "Email");
            m.put("label_map", "Map");
            m.put("label_role", "Role");
            m.put("label_org", "Organisation");
            m.put("label_category", "Category");
            m.put("label_source", "Source");
            m.put("label_updated", "Updated");
            m.put("label_web", "Website");
            m.put("label_web_pt", "Portugal website");
            m.put("label_registry", "Registry");
            m.put("label_founded", "Founded");
            m.put("label_sector", "Sector");
            m.put("label_privacy", "Privacy email");
            m.put("label_legal", "Legal name");
            m.put("label_nif", "Tax ID");
            m.put("label_company", "Trade name");
            m.put("label_social", "Social networks");
            m.put("label_sources", "Sources");
            m.put("label_brochure", "Brochure");
            m.put("label_slug", "Slug");
            m.put("label_coords", "Coordinates");
            m.put("results_for", "Results for \"{query}\"");
            m.put("showing", "showing {n}");
            m.put("more", "... and {n} more. Use --limit 0 to see all.");
            m.put("no_results", "No results.");
            m.put("people_title", "Reference people");
            m.put("contact_people", "Reference people ({n})");
            m.put("provinces_title", "Provinces");
            m.put("stats_generated", "Generated");
            m.put("stats_source", "Source");
            m.put("stats_origin", "Loaded from");
            m.put("stats_stores", "Stores");
            m.put("stats_provinces", "Provinces");
            m.put("stats_towns", "Towns");
            m.put("stats_platforms", "Logistics platforms");
            m.put("stats_people", "Reference people");
            m.put("stats_top", "Top provinces:");
            m.put("export_ok", "Exported to {path}");
            m.put("update_start", "Downloading stores from coviran.es...");
            m.put("update_ok", "Updated {n} stores → {path}");
            m.put("update_fail", "Could not update the data");
            m.put("err_unknown_command", "Unknown command: {cmd}");
            m.put("err_missing_query", "You must provide a search text or a province/town filter.");
            m.put("err_not_found", "No store found for \"{query}\"");
            m.put("err_bad_id", "You must provide a store ID.");
            m.put("err_data", "Dataset not found. Searched: {paths}");
            m.put("usage_hint", "Run 'paginas-amarillas-coviran help' for help.");
            m.put("version_label", "Version");
        } else if (lang.equals("eu")) {
            m.put("app_title", "Covirán enpresaren Orrialde Horiak");
            m.put("help_title", "Covirán · harremanetarako datuak eta erreferentziazko pertsonak");
            m.put("help_usage", "Erabilera: paginas-amarillas-coviran <komandoa> [testua] [aukerak]");
            m.put("help_commands", "Komandoak");
            m.put("help_options", "Aukerak");
            m.put("help_examples", "Adibideak");
            m.put("cmd_search", "bilatu <testua>     Bilatu dendak izenaren, helbidearen, herriaren arabera...");
            m.put("cmd_contact", "kontaktua           Enpresaren harremanetarako datuak eta zuzendaritza");
            m.put("cmd_people", "pertsonak [testua]  Bilatu erreferentziazko pertsonak");
            m.put("cmd_show", "fitxa <id>          Erakutsi denda bat IDaren arabera");
            m.put("cmd_provinces", "probintziak         Dendak probintzia bakoitzeko");
            m.put("cmd_stats", "estatistikak        Datu-multzoaren estatistikak");
            m.put("cmd_export", "esportatu           Esportatu JSON edo CSV formatuan");
            m.put("cmd_update", "eguneratu           Freskatu dendak coviran.es-etik");
            m.put("cmd_help", "laguntza            Laguntza hau");
            m.put("cmd_version", "bertsioa            Bertsioa");
            m.put("opt_lang", "--lang es|en|eu|ast  Interfazearen hizkuntza");
            m.put("opt_data", "--data <fitxategia>  Beste JSON datu-multzo bat");
            m.put("opt_json", "--json               Irteera JSON formatuan");
            m.put("opt_csv", "--csv                Irteera CSV formatuan");
            m.put("opt_limit", "--limit <n>          Gehienezko emaitzak (0 = denak)");
            m.put("opt_province", "--province <izena>   Iragazi probintziaren arabera");
            m.put("opt_town", "--town <izena>       Iragazi udalerriaren arabera");
            m.put("opt_output", "--output <fitxategia> Irteera-fitxategia");
            m.put("opt_format", "--format json|csv    Esportazio-formatua");
            m.put("opt_what", "--what stores|people|all  Zer esportatu");
            m.put("label_id", "ID");
            m.put("label_name", "Izena");
            m.put("label_address", "Helbidea");
            m.put("label_town", "Udalerria");
            m.put("label_province", "Probintzia");
            m.put("label_zip", "Posta-kodea");
            m.put("label_phone", "Telefonoa");
            m.put("label_email", "Helbide elektronikoa");
            m.put("label_map", "Mapa");
            m.put("label_role", "Kargua");
            m.put("label_org", "Erakundea");
            m.put("label_category", "Kategoria");
            m.put("label_source", "Iturria");
            m.put("label_updated", "Eguneratuta");
            m.put("label_web", "Webgunea");
            m.put("label_web_pt", "Portugalgo webgunea");
            m.put("label_registry", "Erregistroa");
            m.put("label_founded", "Sortua");
            m.put("label_sector", "Sektorea");
            m.put("label_privacy", "Pribatutasun-emaila");
            m.put("label_legal", "Izen soziala");
            m.put("label_nif", "IFZ");
            m.put("label_company", "Izen komertziala");
            m.put("label_social", "Sare sozialak");
            m.put("label_sources", "Iturriak");
            m.put("label_brochure", "Folletoa");
            m.put("label_slug", "Slug");
            m.put("label_coords", "Koordenatuak");
            m.put("results_for", "\"{query}\" bilaketaren emaitzak");
            m.put("showing", "{n} erakusten");
            m.put("more", "... eta {n} gehiago. Erabili --limit 0 denak ikusteko.");
            m.put("no_results", "Ez dago emaitzarik.");
            m.put("people_title", "Erreferentziazko pertsonak");
            m.put("contact_people", "Erreferentziazko pertsonak ({n})");
            m.put("provinces_title", "Probintziak");
            m.put("stats_generated", "Sortuta");
            m.put("stats_source", "Iturria");
            m.put("stats_origin", "Hemendik kargatuta");
            m.put("stats_stores", "Dendak");
            m.put("stats_provinces", "Probintziak");
            m.put("stats_towns", "Udalerriak");
            m.put("stats_platforms", "Plataforma logistikoak");
            m.put("stats_people", "Erreferentziazko pertsonak");
            m.put("stats_top", "Probintzia nagusiak:");
            m.put("export_ok", "Esportatuta: {path}");
            m.put("update_start", "Dendak deskargatzen coviran.es-etik...");
            m.put("update_ok", "{n} denda eguneratuta → {path}");
            m.put("update_fail", "Ezin izan da datua eguneratu");
            m.put("err_unknown_command", "Komando ezezaguna: {cmd}");
            m.put("err_missing_query", "Bilaketa-testua edo probintzia/udalerri iragazkia eman behar duzu.");
            m.put("err_not_found", "Ez da dendarik aurkitu: \"{query}\"");
            m.put("err_bad_id", "Denda-ID bat eman behar duzu.");
            m.put("err_data", "Datu-multzoa ez da aurkitu. Bilatutako lekuak: {paths}");
            m.put("usage_hint", "Exekutatu 'paginas-amarillas-coviran laguntza' laguntza lortzeko.");
            m.put("version_label", "Bertsioa");
        } else if (lang.equals("ast")) {
            m.put("app_title", "Páxines Amarilles de la Empresa Covirán");
            m.put("help_title", "Covirán · datos de contautu y persones de referencia");
            m.put("help_usage", "Usu: paginas-amarillas-coviran <comandu> [testu] [opciones]");
            m.put("help_commands", "Comandos");
            m.put("help_options", "Opciones");
            m.put("help_examples", "Exemplos");
            m.put("cmd_search", "buscar <testu>       Buscar tiendes por nome, direición, conceyu...");
            m.put("cmd_contact", "contautu             Datos de contautu y direición de la empresa");
            m.put("cmd_people", "persones [testu]     Buscar persones de referencia");
            m.put("cmd_show", "ficha <id>           Amosar una tienda por ID");
            m.put("cmd_provinces", "provincies           Tiendes por provincia");
            m.put("cmd_stats", "estadístiques        Estadístiques del conxuntu de datos");
            m.put("cmd_export", "esportar             Esportar a JSON o CSV");
            m.put("cmd_update", "actualizar           Anovar tiendes dende coviran.es");
            m.put("cmd_help", "ayuda                Esta aida");
            m.put("cmd_version", "versión              Versión");
            m.put("opt_lang", "--lang es|en|eu|ast  Llingua de la interfaz");
            m.put("opt_data", "--data <ficheru>     Otru conxuntu JSON de datos");
            m.put("opt_json", "--json               Salida JSON");
            m.put("opt_csv", "--csv                Salida CSV");
            m.put("opt_limit", "--limit <n>          Máximu de resultaos (0 = toes)");
            m.put("opt_province", "--province <nome>    Filtrar por provincia");
            m.put("opt_town", "--town <nome>        Filtrar por conceyu");
            m.put("opt_output", "--output <ficheru>   Ficheru de salida");
            m.put("opt_format", "--format json|csv    Formatu d'esportación");
            m.put("opt_what", "--what stores|people|all  Qué esportar");
            m.put("label_id", "ID");
            m.put("label_name", "Nome");
            m.put("label_address", "Direición");
            m.put("label_town", "Conceyu");
            m.put("label_province", "Provincia");
            m.put("label_zip", "Códigu postal");
            m.put("label_phone", "Teléfonu");
            m.put("label_email", "Corréu");
            m.put("label_map", "Mapa");
            m.put("label_role", "Cargu");
            m.put("label_org", "Organización");
            m.put("label_category", "Categoría");
            m.put("label_source", "Fonte");
            m.put("label_updated", "Actualizáu");
            m.put("label_web", "Web");
            m.put("label_web_pt", "Web de Portugal");
            m.put("label_registry", "Rexistru");
            m.put("label_founded", "Fundada");
            m.put("label_sector", "Sector");
            m.put("label_privacy", "Corréu de privacidá");
            m.put("label_legal", "Nome llegal");
            m.put("label_nif", "NIF");
            m.put("label_company", "Nome comercial");
            m.put("label_social", "Redes sociales");
            m.put("label_sources", "Fontes");
            m.put("label_brochure", "Folleto");
            m.put("label_slug", "Slug");
            m.put("label_coords", "Coordenaes");
            m.put("results_for", "Resultaos pa \"{query}\"");
            m.put("showing", "amosando {n}");
            m.put("more", "... y {n} más. Usa --limit 0 pa velo too.");
            m.put("no_results", "Nun hai resultaos.");
            m.put("people_title", "Persones de referencia");
            m.put("contact_people", "Persones de referencia ({n})");
            m.put("provinces_title", "Provincies");
            m.put("stats_generated", "Xeneráu");
            m.put("stats_source", "Fonte");
            m.put("stats_origin", "Cargáu dende");
            m.put("stats_stores", "Tiendes");
            m.put("stats_provinces", "Provincies");
            m.put("stats_towns", "Conceyos");
            m.put("stats_platforms", "Plataformes loxístiques");
            m.put("stats_people", "Persones de referencia");
            m.put("stats_top", "Provincies principales:");
            m.put("export_ok", "Esportáu a {path}");
            m.put("update_start", "Descargando tiendes de coviran.es...");
            m.put("update_ok", "{n} tiendes anovaes → {path}");
            m.put("update_fail", "Nun se pudo anovar los datos");
            m.put("err_unknown_command", "Comandu desconocíu: {cmd}");
            m.put("err_missing_query", "Tienes d'indicar un testu de busca o un filtru de provincia/conceyu.");
            m.put("err_not_found", "Nun s'atopó nenguna tienda pa \"{query}\"");
            m.put("err_bad_id", "Tienes d'indicar un ID de tienda.");
            m.put("err_data", "Nun s'atopó'l conxuntu de datos. Buscóse en: {paths}");
            m.put("usage_hint", "Executa 'paginas-amarillas-coviran ayuda' pa más aida.");
            m.put("version_label", "Versión");
        } else {
            m.put("app_title", APP_NAME);
            m.put("help_title", "Covirán · datos de contacto y personas de referencia");
            m.put("help_usage", "Uso: paginas-amarillas-coviran <comando> [texto] [opciones]");
            m.put("help_commands", "Comandos");
            m.put("help_options", "Opciones");
            m.put("help_examples", "Ejemplos");
            m.put("cmd_search", "buscar <texto>       Busca tiendas por nombre, dirección, municipio...");
            m.put("cmd_contact", "contacto             Datos de contacto y dirección de la empresa");
            m.put("cmd_people", "personas [texto]     Busca personas de referencia");
            m.put("cmd_show", "ficha <id>           Muestra una tienda por ID");
            m.put("cmd_provinces", "provincias           Tiendas por provincia");
            m.put("cmd_stats", "estadisticas         Estadísticas del conjunto de datos");
            m.put("cmd_export", "exportar             Exporta a JSON o CSV");
            m.put("cmd_update", "actualizar           Refresca las tiendas desde coviran.es");
            m.put("cmd_help", "ayuda                Esta ayuda");
            m.put("cmd_version", "version              Versión");
            m.put("opt_lang", "--lang es|en|eu|ast  Idioma de la interfaz");
            m.put("opt_data", "--data <fichero>     Conjunto JSON de datos alternativo");
            m.put("opt_json", "--json               Salida JSON");
            m.put("opt_csv", "--csv                Salida CSV");
            m.put("opt_limit", "--limit <n>          Máximo de resultados (0 = todos)");
            m.put("opt_province", "--province <nombre>  Filtra por provincia");
            m.put("opt_town", "--town <nombre>      Filtra por municipio");
            m.put("opt_output", "--output <fichero>   Fichero de salida");
            m.put("opt_format", "--format json|csv    Formato de exportación");
            m.put("opt_what", "--what stores|people|all  Qué exportar");
            m.put("label_id", "ID");
            m.put("label_name", "Nombre");
            m.put("label_address", "Dirección");
            m.put("label_town", "Municipio");
            m.put("label_province", "Provincia");
            m.put("label_zip", "Código postal");
            m.put("label_phone", "Teléfono");
            m.put("label_email", "Email");
            m.put("label_map", "Mapa");
            m.put("label_role", "Cargo");
            m.put("label_org", "Organización");
            m.put("label_category", "Categoría");
            m.put("label_source", "Fuente");
            m.put("label_updated", "Actualizado");
            m.put("label_web", "Web");
            m.put("label_web_pt", "Web de Portugal");
            m.put("label_registry", "Registro");
            m.put("label_founded", "Fundada");
            m.put("label_sector", "Sector");
            m.put("label_privacy", "Email de privacidad");
            m.put("label_legal", "Razón social");
            m.put("label_nif", "NIF");
            m.put("label_company", "Nombre comercial");
            m.put("label_social", "Redes sociales");
            m.put("label_sources", "Fuentes");
            m.put("label_brochure", "Folleto");
            m.put("label_slug", "Slug");
            m.put("label_coords", "Coordenadas");
            m.put("results_for", "Resultados para \"{query}\"");
            m.put("showing", "mostrando {n}");
            m.put("more", "... y {n} más. Usa --limit 0 para ver todos.");
            m.put("no_results", "No hay resultados.");
            m.put("people_title", "Personas de referencia");
            m.put("contact_people", "Personas de referencia ({n})");
            m.put("provinces_title", "Provincias");
            m.put("stats_generated", "Generado");
            m.put("stats_source", "Fuente");
            m.put("stats_origin", "Cargado desde");
            m.put("stats_stores", "Tiendas");
            m.put("stats_provinces", "Provincias");
            m.put("stats_towns", "Municipios");
            m.put("stats_platforms", "Plataformas logísticas");
            m.put("stats_people", "Personas de referencia");
            m.put("stats_top", "Provincias principales:");
            m.put("export_ok", "Exportado a {path}");
            m.put("update_start", "Descargando tiendas desde coviran.es...");
            m.put("update_ok", "{n} tiendas actualizadas → {path}");
            m.put("update_fail", "No se pudieron actualizar los datos");
            m.put("err_unknown_command", "Comando desconocido: {cmd}");
            m.put("err_missing_query", "Debes indicar un texto de búsqueda o un filtro de provincia/municipio.");
            m.put("err_not_found", "No se encontró ninguna tienda para \"{query}\"");
            m.put("err_bad_id", "Debes indicar un ID de tienda.");
            m.put("err_data", "No se encontró el conjunto de datos. Buscado en: {paths}");
            m.put("usage_hint", "Ejecuta 'paginas-amarillas-coviran ayuda' para obtener ayuda.");
            m.put("version_label", "Versión");
        }
        return m;
    }

    static void printHelp() {
        out.println(T.get("app_title") + " · v" + VERSION);
        out.println(T.get("help_title"));
        out.println();
        out.println(T.get("help_usage"));
        out.println();
        out.println(T.get("help_commands"));
        for (String key : List.of("cmd_search", "cmd_contact", "cmd_people", "cmd_show",
                "cmd_provinces", "cmd_stats", "cmd_export", "cmd_update", "cmd_help",
                "cmd_version")) {
            out.println("  " + T.get(key));
        }
        out.println();
        out.println(T.get("help_options"));
        for (String key : List.of("opt_lang", "opt_data", "opt_json", "opt_csv", "opt_limit",
                "opt_province", "opt_town", "opt_output", "opt_format", "opt_what")) {
            out.println("  " + T.get(key));
        }
        out.println();
        out.println(T.get("help_examples"));
        out.println("  paginas-amarillas-coviran buscar supermercado --province Granada --limit 5");
        out.println("  paginas-amarillas-coviran buscar 958 --json");
        out.println("  paginas-amarillas-coviran personas \"Esteban\"");
        out.println("  paginas-amarillas-coviran ficha 5771");
        out.println("  paginas-amarillas-coviran exportar --format csv --output tiendas.csv");
        out.println("  paginas-amarillas-coviran --lang eu bilatu Granada");
        out.println();
        out.println("Datos: https://www.coviran.es/shops · Uso informativo.");
    }

    /* ------------------------------------------------------------------ */
    /* JSON                                                               */
    /* ------------------------------------------------------------------ */

    static final class Json {
        static Object parse(String text) {
            Parser p = new Parser(text);
            Object value = p.value();
            p.ws();
            if (!p.eof()) {
                throw new IllegalArgumentException("JSON inválido en la posición " + p.i);
            }
            return value;
        }

        static Object parsePrefix(String text) {
            Parser p = new Parser(text);
            return p.value();
        }

        static String pretty(Object value) {
            StringBuilder sb = new StringBuilder();
            write(value, sb, 0, true);
            return sb.toString();
        }

        @SuppressWarnings("unchecked")
        static void write(Object value, StringBuilder sb, int indent, boolean pretty) {
            if (value == null) {
                sb.append("null");
            } else if (value instanceof String s) {
                quote(s, sb);
            } else if (value instanceof Number || value instanceof Boolean) {
                sb.append(value);
            } else if (value instanceof Map<?, ?> map) {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (!first) {
                        sb.append(',');
                    }
                    first = false;
                    newline(sb, indent + 1, pretty);
                    quote(String.valueOf(entry.getKey()), sb);
                    sb.append(pretty ? ": " : ":");
                    write(entry.getValue(), sb, indent + 1, pretty);
                }
                if (!map.isEmpty()) {
                    newline(sb, indent, pretty);
                }
                sb.append('}');
            } else if (value instanceof List<?> list) {
                sb.append('[');
                boolean first = true;
                for (Object item : list) {
                    if (!first) {
                        sb.append(',');
                    }
                    first = false;
                    newline(sb, indent + 1, pretty);
                    write(item, sb, indent + 1, pretty);
                }
                if (!list.isEmpty()) {
                    newline(sb, indent, pretty);
                }
                sb.append(']');
            } else {
                quote(value.toString(), sb);
            }
        }

        static void newline(StringBuilder sb, int indent, boolean pretty) {
            if (!pretty) {
                return;
            }
            sb.append('\n');
            sb.append("  ".repeat(indent));
        }

        static void quote(String value, StringBuilder sb) {
            sb.append('"');
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    case '\b' -> sb.append("\\b");
                    case '\f' -> sb.append("\\f");
                    default -> {
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
            sb.append('"');
        }

        static final class Parser {
            final String s;
            int i;

            Parser(String s) {
                this.s = s;
            }

            boolean eof() {
                return i >= s.length();
            }

            void ws() {
                while (!eof() && Character.isWhitespace(s.charAt(i))) {
                    i++;
                }
            }

            Object value() {
                ws();
                if (eof()) {
                    throw new IllegalArgumentException("JSON incompleto");
                }
                char c = s.charAt(i);
                return switch (c) {
                    case '{' -> object();
                    case '[' -> array();
                    case '"' -> string();
                    case 't' -> keyword("true", Boolean.TRUE);
                    case 'f' -> keyword("false", Boolean.FALSE);
                    case 'n' -> keyword("null", null);
                    default -> number();
                };
            }

            Map<String, Object> object() {
                Map<String, Object> map = new LinkedHashMap<>();
                i++; // {
                ws();
                if (peek('}')) {
                    i++;
                    return map;
                }
                while (true) {
                    ws();
                    String key = string();
                    ws();
                    expect(':');
                    map.put(key, value());
                    ws();
                    if (peek('}')) {
                        i++;
                        return map;
                    }
                    expect(',');
                }
            }

            List<Object> array() {
                List<Object> list = new ArrayList<>();
                i++; // [
                ws();
                if (peek(']')) {
                    i++;
                    return list;
                }
                while (true) {
                    list.add(value());
                    ws();
                    if (peek(']')) {
                        i++;
                        return list;
                    }
                    expect(',');
                }
            }

            String string() {
                ws();
                expect('"');
                StringBuilder sb = new StringBuilder();
                while (!eof()) {
                    char c = s.charAt(i++);
                    if (c == '"') {
                        return sb.toString();
                    }
                    if (c != '\\') {
                        sb.append(c);
                        continue;
                    }
                    char esc = s.charAt(i++);
                    switch (esc) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            String hex = s.substring(i, i + 4);
                            i += 4;
                            sb.append((char) Integer.parseInt(hex, 16));
                        }
                        default -> throw new IllegalArgumentException("Escape JSON inválido: \\" + esc);
                    }
                }
                throw new IllegalArgumentException("Cadena JSON sin cerrar");
            }

            Object number() {
                int start = i;
                if (peek('-')) {
                    i++;
                }
                while (!eof() && Character.isDigit(s.charAt(i))) {
                    i++;
                }
                boolean isDouble = false;
                if (!eof() && s.charAt(i) == '.') {
                    isDouble = true;
                    i++;
                    while (!eof() && Character.isDigit(s.charAt(i))) {
                        i++;
                    }
                }
                if (!eof() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
                    isDouble = true;
                    i++;
                    if (!eof() && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
                        i++;
                    }
                    while (!eof() && Character.isDigit(s.charAt(i))) {
                        i++;
                    }
                }
                String raw = s.substring(start, i);
                if (raw.isEmpty() || raw.equals("-")) {
                    throw new IllegalArgumentException("Número JSON inválido en la posición " + start);
                }
                if (isDouble) {
                    return Double.valueOf(raw);
                }
                return Long.valueOf(raw);
            }

            Object keyword(String word, Object value) {
                if (!s.startsWith(word, i)) {
                    throw new IllegalArgumentException("JSON inválido en la posición " + i);
                }
                i += word.length();
                return value;
            }

            boolean peek(char c) {
                return !eof() && s.charAt(i) == c;
            }

            void expect(char c) {
                if (!peek(c)) {
                    throw new IllegalArgumentException(
                            "Se esperaba '" + c + "' en la posición " + i);
                }
                i++;
            }
        }
    }
}
