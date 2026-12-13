using System.Globalization;
using System.Net.Http;
using System.Reflection;
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;

namespace PaginasAmarillasCoviran;

public static class Program
{
    const string Version = "1.0.0";
    const string AppName = "Páginas Amarillas de la Empresa Covirán";
    const string ShopsUrl = "https://www.coviran.es/shops";
    const string UserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0 Safari/537.36 " +
        "paginas-amarillas-coviran/1.0";

    static readonly JsonSerializerOptions ReadOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.SnakeCaseLower,
        PropertyNameCaseInsensitive = true,
    };

    static readonly JsonSerializerOptions WriteOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.SnakeCaseLower,
        WriteIndented = true,
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };

    static Dictionary<string, string> T = Messages("es");
    static string Lang = "es";

    public static int Main(string[] args)
    {
        Console.OutputEncoding = new UTF8Encoding(false);
        Console.InputEncoding = new UTF8Encoding(false);
        try
        {
            return Run(args);
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine("ERROR: " + ex.Message);
            return 1;
        }
    }

    static int Run(string[] argv)
    {
        var cli = Cli.Parse(argv);
        Lang = cli.Lang;
        T = Messages(Lang);

        if (cli.Help || cli.Command is null)
        {
            PrintHelp();
            return cli.Command is null && !cli.Help ? 2 : 0;
        }

        switch (cli.Command)
        {
            case "version":
                Console.WriteLine($"{AppName} · v{Version}");
                Console.WriteLine($".NET {Environment.Version} · {Environment.OSVersion}");
                return 0;
            case "help":
                PrintHelp();
                return 0;
        }

        var data = Dataset.Load(cli.DataPath);
        return cli.Command switch
        {
            "search" => CmdSearch(data, cli),
            "contact" => CmdContact(data, cli),
            "people" => CmdPeople(data, cli),
            "show" => CmdShow(data, cli),
            "provinces" => CmdProvinces(data, cli),
            "stats" => CmdStats(data, cli),
            "export" => CmdExport(data, cli),
            "update" => CmdUpdate(data, cli),
            _ => Unknown(cli.Command),
        };
    }

    static int Unknown(string command)
    {
        Console.Error.WriteLine(T["err_unknown_command"].Replace("{cmd}", command));
        Console.Error.WriteLine(T["usage_hint"]);
        return 2;
    }

    // ------------------------------------------------------------------
    // CLI
    // ------------------------------------------------------------------

    sealed class Cli
    {
        public string? Command;
        public string Lang = Environment.GetEnvironmentVariable("COVIRAN_LANG") ?? "es";
        public string? DataPath;
        public string? Province;
        public string? Town;
        public string? Output;
        public string Format = "json";
        public string What = "stores";
        public int Limit = 20;
        public bool Json;
        public bool Csv;
        public bool All;
        public bool Help;
        public bool DryRun;
        public readonly List<string> Terms = new();

        public static Cli Parse(string[] argv)
        {
            var cli = new Cli();
            for (int i = 0; i < argv.Length; i++)
            {
                string arg = argv[i];
                string? inline = null;
                int eq = arg.IndexOf('=');
                if (arg.StartsWith("--", StringComparison.Ordinal) && eq > 0)
                {
                    inline = arg[(eq + 1)..];
                    arg = arg[..eq];
                }
                string Value(string option)
                {
                    if (inline is not null) return inline;
                    if (++i >= argv.Length)
                        throw new ArgumentException($"Falta un valor para {option}");
                    return argv[i];
                }
                switch (arg)
                {
                    case "--help":
                    case "-h":
                    case "--ayuda":
                    case "--laguntza":
                        cli.Help = true;
                        break;
                    case "--lang":
                    case "--idioma":
                    case "--hizkuntza":
                        cli.Lang = Value(arg);
                        break;
                    case "--data":
                    case "--datos":
                    case "--datuak":
                        cli.DataPath = Value(arg);
                        break;
                    case "--province":
                    case "--provincia":
                    case "--probintzia":
                        cli.Province = Value(arg);
                        break;
                    case "--town":
                    case "--municipio":
                    case "--udalerria":
                        cli.Town = Value(arg);
                        break;
                    case "--limit":
                    case "--limite":
                    case "--muga":
                        if (!int.TryParse(Value(arg), out cli.Limit))
                            throw new ArgumentException("Valor numérico no válido para " + arg);
                        break;
                    case "--output":
                    case "--salida":
                    case "--irteera":
                        cli.Output = Value(arg);
                        break;
                    case "--format":
                    case "--formato":
                        cli.Format = Value(arg).ToLowerInvariant();
                        break;
                    case "--what":
                    case "--que":
                        cli.What = Value(arg).ToLowerInvariant();
                        break;
                    case "--json":
                        cli.Json = true;
                        break;
                    case "--csv":
                        cli.Csv = true;
                        cli.Format = "csv";
                        break;
                    case "--all":
                    case "--todo":
                    case "--guztiak":
                        cli.All = true;
                        cli.Limit = 0;
                        break;
                    case "--dry-run":
                    case "--simular":
                        cli.DryRun = true;
                        break;
                    default:
                        if (arg.StartsWith("-", StringComparison.Ordinal))
                            throw new ArgumentException("Opción desconocida: " + arg);
                        if (cli.Command is null) cli.Command = CanonicalCommand(arg);
                        else cli.Terms.Add(arg);
                        break;
                }
            }
            if (!new[] { "es", "en", "eu", "ast" }.Contains(cli.Lang))
                throw new ArgumentException("Idioma no válido: " + cli.Lang + " (es, en, eu, ast)");
            return cli;
        }

        static string CanonicalCommand(string raw)
        {
            string c = Normalize(raw);
            return c switch
            {
                "buscar" or "search" or "bilatu" or "guetar" or "busca" => "search",
                "contacto" or "contact" or "kontaktua" or "contautu" => "contact",
                "personas" or "people" or "pertsonak" or "persones" => "people",
                "ficha" or "show" or "fitxa" => "show",
                "provincias" or "provinces" or "probintziak" or "provincies" => "provinces",
                "estadisticas" or "stats" or "estatistikak" or "estadistiques" => "stats",
                "exportar" or "export" or "esportatu" or "esportar" => "export",
                "actualizar" or "update" or "eguneratu" => "update",
                "ayuda" or "help" or "laguntza" => "help",
                "version" or "bertsioa" => "version",
                _ => raw,
            };
        }
    }

    // ------------------------------------------------------------------
    // Dataset
    // ------------------------------------------------------------------

    sealed class Dataset
    {
        public Meta Meta { get; set; } = new();
        public Company Company { get; set; } = new();
        public List<Person> Leadership { get; set; } = new();
        public List<Platform> Platforms { get; set; } = new();
        public List<Person> People { get; set; } = new();
        public List<Store> Stores { get; set; } = new();
        [JsonIgnore] public string Origin { get; set; } = "";

        public static Dataset Load(string? explicitPath)
        {
            var candidates = new List<string>();
            if (!string.IsNullOrWhiteSpace(explicitPath))
            {
                candidates.Add(explicitPath);
            }
            else
            {
                string? env = Environment.GetEnvironmentVariable("COVIRAN_DATA");
                if (!string.IsNullOrWhiteSpace(env)) candidates.Add(env);
                candidates.Add(Path.Combine("data", "coviran.json"));
                candidates.Add(Path.Combine("..", "data", "coviran.json"));
                string baseDir = AppContext.BaseDirectory;
                candidates.Add(Path.Combine(baseDir, "data", "coviran.json"));
                candidates.Add(Path.Combine(baseDir, "..", "data", "coviran.json"));
                candidates.Add(Path.Combine(baseDir, "..", "..", "data", "coviran.json"));
            }
            foreach (string candidate in candidates)
            {
                if (File.Exists(candidate))
                {
                    string json = File.ReadAllText(candidate, Encoding.UTF8);
                    return FromJson(json, Path.GetFullPath(candidate));
                }
            }
            using Stream? stream = Assembly.GetExecutingAssembly()
                .GetManifestResourceStream("coviran.json");
            if (stream is not null)
            {
                using var reader = new StreamReader(stream, Encoding.UTF8);
                return FromJson(reader.ReadToEnd(), "recurso embebido en el ejecutable");
            }
            throw new FileNotFoundException(
                T["err_data"].Replace("{paths}", string.Join(", ", candidates)));
        }

        static Dataset FromJson(string json, string origin)
        {
            var data = JsonSerializer.Deserialize<Dataset>(json, ReadOptions)
                       ?? throw new InvalidOperationException("El fichero de datos no es válido");
            data.Origin = origin;
            return data;
        }
    }

    sealed class Meta
    {
        public string Name { get; set; } = "";
        public string Program { get; set; } = "";
        public string Version { get; set; } = "";
        public string GeneratedAt { get; set; } = "";
        public string Source { get; set; } = "";
        public string SourceSecondary { get; set; } = "";
        public string SourceContact { get; set; } = "";
        public string SourceLegal { get; set; } = "";
        public List<string> Sources { get; set; } = new();
        public string License { get; set; } = "";
        public Counts Counts { get; set; } = new();
    }

    sealed class Counts
    {
        public int Stores { get; set; }
        public int Provinces { get; set; }
        public int Towns { get; set; }
        public int Platforms { get; set; }
        public int People { get; set; }
    }

    sealed class Company
    {
        public string DisplayName { get; set; } = "";
        public string LegalName { get; set; } = "";
        public string Nif { get; set; } = "";
        public string Registry { get; set; } = "";
        public string Address { get; set; } = "";
        public string Headquarters { get; set; } = "";
        public string Phone { get; set; } = "";
        public string Email { get; set; } = "";
        public string PrivacyEmail { get; set; } = "";
        public string Website { get; set; } = "";
        public string WebsitePt { get; set; } = "";
        public int Founded { get; set; }
        public string Sector { get; set; } = "";
        public Dictionary<string, string> Social { get; set; } = new();
        public List<string> Sources { get; set; } = new();
    }

    sealed class Person
    {
        public string Name { get; set; } = "";
        public string Role { get; set; } = "";
        public string Organization { get; set; } = "";
        public string Category { get; set; } = "";
        public string Phone { get; set; } = "";
        public string Email { get; set; } = "";
        public string Source { get; set; } = "";
        public string Updated { get; set; } = "";
    }

    sealed class Platform
    {
        public string Id { get; set; } = "";
        public string Name { get; set; } = "";
        public string Zone { get; set; } = "";
        public string Address { get; set; } = "";
        public List<string> Phones { get; set; } = new();
        public double? Lat { get; set; }
        public double? Lon { get; set; }
        public List<Responsible> Responsible { get; set; } = new();
        public string Source { get; set; } = "";
    }

    sealed class Responsible
    {
        public string Name { get; set; } = "";
        public string Role { get; set; } = "";
    }

    sealed class Store
    {
        public int Id { get; set; }
        public string Name { get; set; } = "";
        public string Address { get; set; } = "";
        public string Town { get; set; } = "";
        public string Province { get; set; } = "";
        public string Zip { get; set; } = "";
        public List<string> Phones { get; set; } = new();
        public string Email { get; set; } = "";
        public string? Slug { get; set; }
        public string? Brochure { get; set; }
        public double? Lat { get; set; }
        public double? Lon { get; set; }
    }

    // ------------------------------------------------------------------
    // Comandos
    // ------------------------------------------------------------------

    static int CmdSearch(Dataset data, Cli cli)
    {
        string query = string.Join(" ", cli.Terms).Trim();
        if (query.Length == 0 && string.IsNullOrWhiteSpace(cli.Province)
            && string.IsNullOrWhiteSpace(cli.Town))
        {
            Console.Error.WriteLine(T["err_missing_query"]);
            return 2;
        }
        var results = data.Stores
            .Where(s => Matches(s, query, cli.Province, cli.Town))
            .ToList();
        int total = results.Count;
        int limit = cli.All ? 0 : cli.Limit;
        var shown = limit > 0 && total > limit ? results.Take(limit).ToList() : results;

        if (cli.Json || cli.Csv)
        {
            if (cli.Csv)
            {
                Console.Write(StoresCsv(shown));
            }
            else
            {
                Console.WriteLine(JsonSerializer.Serialize(new
                {
                    query,
                    count = shown.Count,
                    total,
                    results = shown,
                }, WriteOptions));
            }
            return 0;
        }

        Console.WriteLine(T["results_for"].Replace("{query}", query)
            + ": " + total + Showing(shown.Count, total));
        Console.WriteLine();
        for (int i = 0; i < shown.Count; i++)
        {
            PrintStore(shown[i]);
            if (i + 1 < shown.Count) Console.WriteLine();
        }
        if (total > shown.Count)
        {
            Console.WriteLine();
            Console.WriteLine(T["more"].Replace("{n}", (total - shown.Count).ToString()));
        }
        return 0;
    }

    static int CmdShow(Dataset data, Cli cli)
    {
        if (cli.Terms.Count == 0)
        {
            Console.Error.WriteLine(T["err_bad_id"]);
            return 2;
        }
        string raw = cli.Terms[0];
        Store? store = data.Stores.FirstOrDefault(s => s.Id.ToString() == raw);
        if (store is null)
        {
            Console.Error.WriteLine(T["err_not_found"].Replace("{query}", raw));
            return 1;
        }
        if (cli.Json)
        {
            Console.WriteLine(JsonSerializer.Serialize(store, WriteOptions));
        }
        else if (cli.Csv)
        {
            Console.Write(StoresCsv(new List<Store> { store }));
        }
        else
        {
            PrintStore(store);
            if (!string.IsNullOrWhiteSpace(store.Brochure))
                Console.WriteLine("  " + T["label_brochure"] + ": " + store.Brochure);
            if (!string.IsNullOrWhiteSpace(store.Slug))
                Console.WriteLine("  " + T["label_slug"] + ": " + store.Slug);
            if (store.Lat is not null && store.Lon is not null)
                Console.WriteLine("  " + T["label_coords"] + ": " + Inv(store.Lat)
                    + ", " + Inv(store.Lon));
        }
        return 0;
    }

    static int CmdContact(Dataset data, Cli cli)
    {
        var company = data.Company;
        if (cli.Json)
        {
            Console.WriteLine(JsonSerializer.Serialize(new
            {
                company,
                leadership = data.Leadership,
            }, WriteOptions));
            return 0;
        }
        Console.WriteLine(T["app_title"].ToUpperInvariant());
        Console.WriteLine(new string('=', Math.Clamp(T["app_title"].Length + 8, 40, 70)));
        Line(T["label_company"], company.DisplayName);
        Line(T["label_legal"], company.LegalName);
        Line(T["label_nif"], company.Nif);
        Line(T["label_registry"], company.Registry);
        Line(T["label_address"], company.Address);
        Line(T["label_phone"], company.Phone);
        Line(T["label_email"], company.Email);
        Line(T["label_privacy"], company.PrivacyEmail);
        Line(T["label_web"], company.Website);
        Line(T["label_web_pt"], company.WebsitePt);
        Line(T["label_founded"], company.Founded.ToString());
        Line(T["label_sector"], company.Sector);
        if (company.Social.Count > 0)
        {
            Console.WriteLine();
            Console.WriteLine(T["label_social"] + ":");
            foreach (var entry in company.Social)
                Console.WriteLine("  - " + entry.Key + ": " + entry.Value);
        }
        Console.WriteLine();
        Console.WriteLine(T["contact_people"].Replace("{n}", data.Leadership.Count.ToString()) + ":");
        foreach (var person in data.Leadership)
            Console.WriteLine("  - " + person.Name + " · " + person.Role);
        Console.WriteLine();
        Console.WriteLine(T["label_sources"] + ":");
        foreach (string source in company.Sources)
            Console.WriteLine("  - " + source);
        return 0;
    }

    static int CmdPeople(Dataset data, Cli cli)
    {
        string query = string.Join(" ", cli.Terms).Trim();
        var results = data.People
            .Where(p => MatchesPerson(p, query))
            .ToList();
        int total = results.Count;
        int limit = cli.All ? 0 : cli.Limit;
        var shown = limit > 0 && total > limit ? results.Take(limit).ToList() : results;

        if (cli.Json)
        {
            Console.WriteLine(JsonSerializer.Serialize(new
            {
                query,
                count = shown.Count,
                total,
                results = shown,
            }, WriteOptions));
            return 0;
        }
        if (cli.Csv)
        {
            Console.Write(PeopleCsv(shown));
            return 0;
        }
        Console.WriteLine(T["people_title"] + ": " + total + Showing(shown.Count, total));
        Console.WriteLine();
        for (int i = 0; i < shown.Count; i++)
        {
            PrintPerson(shown[i]);
            if (i + 1 < shown.Count) Console.WriteLine();
        }
        if (total > shown.Count)
        {
            Console.WriteLine();
            Console.WriteLine(T["more"].Replace("{n}", (total - shown.Count).ToString()));
        }
        return 0;
    }

    static int CmdProvinces(Dataset data, Cli cli)
    {
        var rows = data.Stores
            .GroupBy(s => s.Province)
            .Select(g => new { province = g.Key, count = g.Count() })
            .OrderByDescending(x => x.count)
            .ThenBy(x => x.province, StringComparer.OrdinalIgnoreCase)
            .ToList();
        if (cli.Json)
        {
            Console.WriteLine(JsonSerializer.Serialize(rows, WriteOptions));
            return 0;
        }
        Console.WriteLine(T["provinces_title"] + ": " + rows.Count);
        Console.WriteLine();
        foreach (var row in rows)
            Console.WriteLine($"{row.count,5}  {row.province}");
        return 0;
    }

    static int CmdStats(Dataset data, Cli cli)
    {
        if (cli.Json)
        {
            Console.WriteLine(JsonSerializer.Serialize(new
            {
                meta = data.Meta,
                data_origin = data.Origin,
            }, WriteOptions));
            return 0;
        }
        Console.WriteLine(T["app_title"] + " · v" + (string.IsNullOrEmpty(data.Meta.Version)
            ? Version : data.Meta.Version));
        Line(T["stats_generated"], data.Meta.GeneratedAt);
        Line(T["stats_source"], data.Meta.Source);
        Line(T["stats_origin"], data.Origin);
        Line(T["stats_stores"], data.Meta.Counts.Stores.ToString());
        Line(T["stats_provinces"], data.Meta.Counts.Provinces.ToString());
        Line(T["stats_towns"], data.Meta.Counts.Towns.ToString());
        Line(T["stats_platforms"], data.Meta.Counts.Platforms.ToString());
        Line(T["stats_people"], data.Meta.Counts.People.ToString());
        Console.WriteLine();
        Console.WriteLine(T["stats_top"]);
        foreach (var row in data.Stores
                     .GroupBy(s => s.Province)
                     .Select(g => new { province = g.Key, count = g.Count() })
                     .OrderByDescending(x => x.count)
                     .ThenBy(x => x.province, StringComparer.OrdinalIgnoreCase)
                     .Take(10))
        {
            Console.WriteLine($"{row.count,5}  {row.province}");
        }
        return 0;
    }

    static int CmdExport(Dataset data, Cli cli)
    {
        string format = cli.Csv ? "csv" : cli.Format;
        if (format is not ("json" or "csv"))
        {
            Console.Error.WriteLine("Formato no válido: " + format + " (json, csv)");
            return 2;
        }
        string output = string.IsNullOrWhiteSpace(cli.Output)
            ? "coviran-export." + format : cli.Output;
        string? dir = Path.GetDirectoryName(Path.GetFullPath(output));
        if (!string.IsNullOrWhiteSpace(dir)) Directory.CreateDirectory(dir);

        string what = cli.What;
        string content;
        if (what is "all" or "todo")
        {
            if (format != "json")
            {
                Console.Error.WriteLine("El formato CSV solo admite --que tiendas o --que personas");
                return 2;
            }
            content = JsonSerializer.Serialize(data, WriteOptions);
        }
        else if (what is "people" or "personas")
        {
            content = format == "csv"
                ? PeopleCsv(data.People)
                : JsonSerializer.Serialize(new { count = data.People.Count, people = data.People }, WriteOptions);
        }
        else if (what is "stores" or "tiendas")
        {
            content = format == "csv"
                ? StoresCsv(data.Stores)
                : JsonSerializer.Serialize(new { count = data.Stores.Count, stores = data.Stores }, WriteOptions);
        }
        else
        {
            Console.Error.WriteLine("Valor no válido para --que: " + what + " (tiendas, personas, todo)");
            return 2;
        }
        File.WriteAllText(output, content + Environment.NewLine, new UTF8Encoding(false));
        Console.WriteLine(T["export_ok"].Replace("{path}", Path.GetFullPath(output)));
        return 0;
    }

    static int CmdUpdate(Dataset data, Cli cli)
    {
        Console.WriteLine(T["update_start"]);
        string html = HttpGet(ShopsUrl);
        var stores = ParseStores(html);
        if (stores.Count == 0) throw new InvalidOperationException(T["update_fail"]);
        data.Stores = stores;
        data.Meta.GeneratedAt = DateTimeOffset.UtcNow.UtcDateTime
            .ToString("yyyy-MM-dd'T'HH:mm:ss'Z'", CultureInfo.InvariantCulture);
        data.Meta.Source = ShopsUrl;
        data.Meta.Counts.Stores = stores.Count;
        data.Meta.Counts.Provinces = stores.Select(s => s.Province).Distinct().Count();
        data.Meta.Counts.Towns = stores.Select(s => s.Province + "|" + s.Town).Distinct().Count();
        if (cli.DryRun)
        {
            Console.WriteLine(T["update_ok"]
                .Replace("{n}", stores.Count.ToString())
                .Replace("{path}", "(simulación)"));
            return 0;
        }
        string output = string.IsNullOrWhiteSpace(cli.Output)
            ? "coviran-updated.json" : cli.Output;
        string? dir = Path.GetDirectoryName(Path.GetFullPath(output));
        if (!string.IsNullOrWhiteSpace(dir)) Directory.CreateDirectory(dir);
        File.WriteAllText(output, JsonSerializer.Serialize(data, WriteOptions) + Environment.NewLine,
            new UTF8Encoding(false));
        Console.WriteLine(T["update_ok"]
            .Replace("{n}", stores.Count.ToString())
            .Replace("{path}", Path.GetFullPath(output)));
        return 0;
    }

    // ------------------------------------------------------------------
    // Búsqueda y salida
    // ------------------------------------------------------------------

    static bool Matches(Store store, string query, string? province, string? town)
    {
        if (!string.IsNullOrWhiteSpace(province)
            && !Normalize(store.Province).Contains(Normalize(province), StringComparison.Ordinal))
            return false;
        if (!string.IsNullOrWhiteSpace(town)
            && !Normalize(store.Town).Contains(Normalize(town), StringComparison.Ordinal))
            return false;
        if (query.Length == 0) return true;
        string haystack = Normalize(string.Join(" ",
            store.Name, store.Address, store.Town, store.Province, store.Zip,
            string.Join(" ", store.Phones), store.Email, store.Slug));
        foreach (string term in query.Split(' ', StringSplitOptions.RemoveEmptyEntries))
            if (!haystack.Contains(Normalize(term), StringComparison.Ordinal))
                return false;
        return true;
    }

    static bool MatchesPerson(Person person, string query)
    {
        if (query.Length == 0) return true;
        string haystack = Normalize(string.Join(" ",
            person.Name, person.Role, person.Organization, person.Category,
            person.Phone, person.Email));
        foreach (string term in query.Split(' ', StringSplitOptions.RemoveEmptyEntries))
            if (!haystack.Contains(Normalize(term), StringComparison.Ordinal))
                return false;
        return true;
    }

    static void PrintStore(Store store)
    {
        Console.WriteLine($"[{store.Id}] {store.Name}");
        string location = store.Address;
        if (!string.IsNullOrWhiteSpace(store.Zip))
            location += (location.Length > 0 ? ", " : "") + store.Zip;
        if (!string.IsNullOrWhiteSpace(store.Town))
            location += (location.Length > 0 ? ", " : "") + store.Town;
        if (!string.IsNullOrWhiteSpace(store.Province))
            location += location.Length > 0 ? " (" + store.Province + ")" : store.Province;
        Line("  " + T["label_address"], location);
        if (store.Phones.Count > 0)
            Line("  " + T["label_phone"], string.Join(" / ", store.Phones));
        if (!string.IsNullOrWhiteSpace(store.Email))
            Line("  " + T["label_email"], store.Email);
        if (store.Lat is not null && store.Lon is not null)
            Line("  " + T["label_map"], "https://www.google.com/maps?q="
                + Inv(store.Lat) + "," + Inv(store.Lon));
    }

    static void PrintPerson(Person person)
    {
        Console.WriteLine("[" + person.Name + "]");
        Line("  " + T["label_role"], person.Role);
        Line("  " + T["label_org"], person.Organization);
        Line("  " + T["label_category"], person.Category);
        if (!string.IsNullOrWhiteSpace(person.Phone))
            Line("  " + T["label_phone"], person.Phone);
        if (!string.IsNullOrWhiteSpace(person.Email))
            Line("  " + T["label_email"], person.Email);
        if (!string.IsNullOrWhiteSpace(person.Source))
            Line("  " + T["label_source"], person.Source);
        if (!string.IsNullOrWhiteSpace(person.Updated))
            Line("  " + T["label_updated"], person.Updated);
    }

    static void Line(string label, string value) => Console.WriteLine(label + ": " + value);

    static string Showing(int shown, int total) =>
        shown == total ? "" : " (" + T["showing"].Replace("{n}", shown.ToString()) + ")";

    static string StoresCsv(List<Store> rows)
    {
        var sb = new StringBuilder();
        sb.Append("id,name,address,town,province,zip,phones,email,slug,brochure,lat,lon\n");
        foreach (var row in rows)
        {
            sb.Append(row.Id).Append(',')
                .Append(Csv(row.Name)).Append(',')
                .Append(Csv(row.Address)).Append(',')
                .Append(Csv(row.Town)).Append(',')
                .Append(Csv(row.Province)).Append(',')
                .Append(Csv(row.Zip)).Append(',')
                .Append(Csv(string.Join("; ", row.Phones))).Append(',')
                .Append(Csv(row.Email)).Append(',')
                .Append(Csv(row.Slug)).Append(',')
                .Append(Csv(row.Brochure)).Append(',')
                .Append(row.Lat is null ? "" : Inv(row.Lat)).Append(',')
                .Append(row.Lon is null ? "" : Inv(row.Lon)).Append('\n');
        }
        return sb.ToString();
    }

    static string PeopleCsv(List<Person> rows)
    {
        var sb = new StringBuilder();
        sb.Append("name,role,organization,category,phone,email,source,updated\n");
        foreach (var row in rows)
        {
            sb.Append(Csv(row.Name)).Append(',')
                .Append(Csv(row.Role)).Append(',')
                .Append(Csv(row.Organization)).Append(',')
                .Append(Csv(row.Category)).Append(',')
                .Append(Csv(row.Phone)).Append(',')
                .Append(Csv(row.Email)).Append(',')
                .Append(Csv(row.Source)).Append(',')
                .Append(Csv(row.Updated)).Append('\n');
        }
        return sb.ToString();
    }

    static string Csv(string? value) => "\"" + (value ?? "").Replace("\"", "\"\"") + "\"";
    static string Inv(double? value) => (value ?? 0).ToString(CultureInfo.InvariantCulture);

    // ------------------------------------------------------------------
    // Actualización online
    // ------------------------------------------------------------------

    static string HttpGet(string url)
    {
        using var client = new HttpClient { Timeout = TimeSpan.FromSeconds(60) };
        client.DefaultRequestHeaders.UserAgent.ParseAdd(UserAgent);
        using var response = client.GetAsync(url).GetAwaiter().GetResult();
        response.EnsureSuccessStatusCode();
        return response.Content.ReadAsStringAsync().GetAwaiter().GetResult();
    }

    static List<Store> ParseStores(string html)
    {
        string payload = RscPayload(html);
        string marker = "\"shops\":[";
        int index = payload.IndexOf(marker, StringComparison.Ordinal);
        if (index < 0) throw new InvalidOperationException("No se encontró la lista de tiendas");
        int start = index + marker.Length - 1;
        string array = ExtractJsonValue(payload, start);
        using var doc = JsonDocument.Parse(array);
        var stores = new List<Store>();
        foreach (var item in doc.RootElement.EnumerateArray())
        {
            var store = new Store
            {
                Id = item.GetProperty("id").GetInt32(),
                Name = GetString(item, "name").Trim(),
                Address = GetString(item, "address").Trim(),
                Town = TitleCase(GetString(item, "town")),
                Province = CanonicalProvince(GetString(item, "province")),
                Zip = GetString(item, "zip_code").Trim(),
                Email = GetString(item, "email").Trim(),
                Slug = GetNullableString(item, "slug"),
                Brochure = GetNullableString(item, "brochure"),
            };
            if (item.TryGetProperty("location", out var location)
                && location.ValueKind == JsonValueKind.Object)
            {
                if (location.TryGetProperty("latitude", out var lat)
                    && lat.ValueKind == JsonValueKind.Number)
                    store.Lat = lat.GetDouble();
                if (location.TryGetProperty("longitude", out var lon)
                    && lon.ValueKind == JsonValueKind.Number)
                    store.Lon = lon.GetDouble();
            }
            if (item.TryGetProperty("phone", out var phones)
                && phones.ValueKind == JsonValueKind.Array)
            {
                foreach (var entry in phones.EnumerateArray())
                {
                    string phone = GetString(entry, "phone").Trim();
                    if (phone.Length > 0 && phone != "0" && !store.Phones.Contains(phone))
                        store.Phones.Add(phone);
                }
            }
            stores.Add(store);
        }
        stores.Sort((a, b) =>
        {
            int cmp = string.CompareOrdinal(Normalize(a.Name), Normalize(b.Name));
            return cmp != 0 ? cmp : a.Id.CompareTo(b.Id);
        });
        return stores;
    }

    static string RscPayload(string html)
    {
        var regex = new Regex("self\\.__next_f\\.push\\(\\[1,(\"(?:[^\"\\\\]|\\\\.)*\")\\]\\)");
        var sb = new StringBuilder();
        foreach (Match match in regex.Matches(html))
        {
            string? part = JsonSerializer.Deserialize<string>(match.Groups[1].Value);
            if (part is not null) sb.Append(part);
        }
        return sb.ToString();
    }

    static string ExtractJsonValue(string text, int start)
    {
        char open = text[start];
        char close = open == '[' ? ']' : '}';
        int depth = 0;
        bool inString = false;
        bool escape = false;
        for (int i = start; i < text.Length; i++)
        {
            char c = text[i];
            if (inString)
            {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == open) depth++;
            else if (c == close)
            {
                depth--;
                if (depth == 0) return text.Substring(start, i - start + 1);
            }
        }
        throw new InvalidOperationException("JSON incompleto en la respuesta de Covirán");
    }

    static string GetString(JsonElement element, string property) =>
        element.TryGetProperty(property, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString() ?? "" : "";

    static string? GetNullableString(JsonElement element, string property) =>
        element.TryGetProperty(property, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString() : null;

    // ------------------------------------------------------------------
    // Normalización
    // ------------------------------------------------------------------

    static string Normalize(string? value)
    {
        if (string.IsNullOrEmpty(value)) return "";
        var decomposed = value.Normalize(NormalizationForm.FormD);
        var sb = new StringBuilder();
        bool lastSpace = false;
        foreach (char ch in decomposed)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(ch) == UnicodeCategory.NonSpacingMark)
                continue;
            char c = char.ToLowerInvariant(ch);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))
            {
                sb.Append(c);
                lastSpace = false;
            }
            else if (!lastSpace)
            {
                sb.Append(' ');
                lastSpace = true;
            }
        }
        return sb.ToString().Trim();
    }

    static string StripAccents(string? value)
    {
        if (string.IsNullOrEmpty(value)) return "";
        var decomposed = value.Normalize(NormalizationForm.FormD);
        var sb = new StringBuilder();
        foreach (char ch in decomposed)
            if (CharUnicodeInfo.GetUnicodeCategory(ch) != UnicodeCategory.NonSpacingMark)
                sb.Append(ch);
        return sb.ToString();
    }

    static readonly HashSet<string> SmallWords = new()
    {
        "de", "del", "la", "las", "los", "y", "e", "el", "en", "a", "al",
        "da", "das", "do", "dos", "di", "du", "van", "von", "der", "den",
    };

    static string TitleCase(string? value)
    {
        string clean = Regex.Replace((value ?? "").Trim(), @"\s+", " ");
        if (clean.Length == 0 || clean != clean.ToUpperInvariant()) return clean;
        string[] parts = Regex.Split(clean.ToLowerInvariant(), @"([\s\-/()]+)");
        var sb = new StringBuilder();
        bool capNext = true;
        foreach (string part in parts)
        {
            if (part.Length == 0) continue;
            if (Regex.IsMatch(part, @"^[\s\-/()]+$"))
            {
                sb.Append(part);
                capNext = true;
                continue;
            }
            if (capNext)
            {
                sb.Append(char.ToUpperInvariant(part[0])).Append(part[1..]);
                capNext = false;
            }
            else if (SmallWords.Contains(part))
            {
                sb.Append(part);
            }
            else
            {
                sb.Append(char.ToUpperInvariant(part[0])).Append(part[1..]);
            }
        }
        return sb.ToString();
    }

    static readonly List<string> CanonicalProvinces = new()
    {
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
        "Viana do Castelo", "Vila Real", "Viseu", "Gibraltar", "Bioko Norte",
    };

    static readonly Dictionary<string, string> ProvinceAliases = new()
    {
        ["ARABA/ALAVA"] = "Álava",
        ["ALAVA"] = "Álava",
        ["ALICANTE"] = "Alicante/Alacant",
        ["ASTURIAS (PRINCIPADO DE)"] = "Asturias",
        ["BIZKAIA - VIZCAYA"] = "Bizkaia",
        ["VIZCAYA"] = "Bizkaia",
        ["CASTELLON"] = "Castellón/Castelló",
        ["CASTELLON / CASTELLO"] = "Castellón/Castelló",
        ["CORUNA (A)"] = "A Coruña",
        ["A CORUNA"] = "A Coruña",
        ["CORUNA, A"] = "A Coruña",
        ["GIPUZKOA / GUIPUZCOA"] = "Gipuzkoa",
        ["GUIPUZCOA"] = "Gipuzkoa",
        ["LA RIOJA"] = "La Rioja",
        ["VALENCIA"] = "Valencia/València",
        ["VALENCIA/VALENCIA"] = "Valencia/València",
    };

    static string CanonicalProvince(string? value)
    {
        string key = StripAccents(value).ToUpperInvariant().Trim();
        key = Regex.Replace(key, @"\s+", " ");
        if (ProvinceAliases.TryGetValue(key, out string? alias)) return alias;
        string normalized = Normalize(value);
        foreach (string province in CanonicalProvinces)
            if (Normalize(province) == normalized)
                return province;
        return TitleCase(value);
    }

    // ------------------------------------------------------------------
    // Mensajes
    // ------------------------------------------------------------------

    static Dictionary<string, string> Messages(string lang)
    {
        var m = new Dictionary<string, string>();
        if (lang == "en")
        {
            m["app_title"] = "Covirán Yellow Pages";
            m["help_title"] = "Covirán · contact data and reference people";
            m["help_usage"] = "Usage: paginas-amarillas-coviran <command> [text] [options]";
            m["help_commands"] = "Commands";
            m["help_options"] = "Options";
            m["help_examples"] = "Examples";
            m["cmd_search"] = "search <text>        Search stores by name, address, town, phone...";
            m["cmd_contact"] = "contact             Company contact data and board";
            m["cmd_people"] = "people [text]       Search reference people";
            m["cmd_show"] = "show <id>           Show a store by ID";
            m["cmd_provinces"] = "provinces           Stores per province";
            m["cmd_stats"] = "stats               Dataset statistics";
            m["cmd_export"] = "export              Export to JSON or CSV";
            m["cmd_update"] = "update              Refresh stores from coviran.es";
            m["cmd_help"] = "help                This help";
            m["cmd_version"] = "version             Version";
            m["opt_lang"] = "--lang es|en|eu|ast  Interface language";
            m["opt_data"] = "--data <file>        Alternative JSON dataset";
            m["opt_json"] = "--json               JSON output";
            m["opt_csv"] = "--csv                CSV output";
            m["opt_limit"] = "--limit <n>          Maximum results (0 = all)";
            m["opt_province"] = "--province <name>    Filter by province";
            m["opt_town"] = "--town <name>        Filter by town";
            m["opt_output"] = "--output <file>      Output file for export/update";
            m["opt_format"] = "--format json|csv    Export format";
            m["opt_what"] = "--what stores|people|all  What to export";
            m["label_id"] = "ID";
            m["label_name"] = "Name";
            m["label_address"] = "Address";
            m["label_town"] = "Town";
            m["label_province"] = "Province";
            m["label_zip"] = "Postcode";
            m["label_phone"] = "Phone";
            m["label_email"] = "Email";
            m["label_map"] = "Map";
            m["label_role"] = "Role";
            m["label_org"] = "Organisation";
            m["label_category"] = "Category";
            m["label_source"] = "Source";
            m["label_updated"] = "Updated";
            m["label_web"] = "Website";
            m["label_web_pt"] = "Portugal website";
            m["label_registry"] = "Registry";
            m["label_founded"] = "Founded";
            m["label_sector"] = "Sector";
            m["label_privacy"] = "Privacy email";
            m["label_legal"] = "Legal name";
            m["label_nif"] = "Tax ID";
            m["label_company"] = "Trade name";
            m["label_social"] = "Social networks";
            m["label_sources"] = "Sources";
            m["label_brochure"] = "Brochure";
            m["label_slug"] = "Slug";
            m["label_coords"] = "Coordinates";
            m["results_for"] = "Results for \"{query}\"";
            m["showing"] = "showing {n}";
            m["more"] = "... and {n} more. Use --limit 0 to see all.";
            m["no_results"] = "No results.";
            m["people_title"] = "Reference people";
            m["contact_people"] = "Reference people ({n})";
            m["provinces_title"] = "Provinces";
            m["stats_generated"] = "Generated";
            m["stats_source"] = "Source";
            m["stats_origin"] = "Loaded from";
            m["stats_stores"] = "Stores";
            m["stats_provinces"] = "Provinces";
            m["stats_towns"] = "Towns";
            m["stats_platforms"] = "Logistics platforms";
            m["stats_people"] = "Reference people";
            m["stats_top"] = "Top provinces:";
            m["export_ok"] = "Exported to {path}";
            m["update_start"] = "Downloading stores from coviran.es...";
            m["update_ok"] = "Updated {n} stores → {path}";
            m["update_fail"] = "Could not update the data";
            m["err_unknown_command"] = "Unknown command: {cmd}";
            m["err_missing_query"] = "You must provide a search text or a province/town filter.";
            m["err_not_found"] = "No store found for \"{query}\"";
            m["err_bad_id"] = "You must provide a store ID.";
            m["err_data"] = "Dataset not found. Searched: {paths}";
            m["usage_hint"] = "Run 'paginas-amarillas-coviran help' for help.";
            m["version_label"] = "Version";
        }
        else if (lang == "eu")
        {
            m["app_title"] = "Covirán enpresaren Orrialde Horiak";
            m["help_title"] = "Covirán · harremanetarako datuak eta erreferentziazko pertsonak";
            m["help_usage"] = "Erabilera: paginas-amarillas-coviran <komandoa> [testua] [aukerak]";
            m["help_commands"] = "Komandoak";
            m["help_options"] = "Aukerak";
            m["help_examples"] = "Adibideak";
            m["cmd_search"] = "bilatu <testua>     Bilatu dendak izenaren, helbidearen, herriaren arabera...";
            m["cmd_contact"] = "kontaktua           Enpresaren harremanetarako datuak eta zuzendaritza";
            m["cmd_people"] = "pertsonak [testua]  Bilatu erreferentziazko pertsonak";
            m["cmd_show"] = "fitxa <id>          Erakutsi denda bat IDaren arabera";
            m["cmd_provinces"] = "probintziak         Dendak probintzia bakoitzeko";
            m["cmd_stats"] = "estatistikak        Datu-multzoaren estatistikak";
            m["cmd_export"] = "esportatu           Esportatu JSON edo CSV formatuan";
            m["cmd_update"] = "eguneratu           Freskatu dendak coviran.es-etik";
            m["cmd_help"] = "laguntza            Laguntza hau";
            m["cmd_version"] = "bertsioa            Bertsioa";
            m["opt_lang"] = "--lang es|en|eu|ast  Interfazearen hizkuntza";
            m["opt_data"] = "--data <fitxategia>  Beste JSON datu-multzo bat";
            m["opt_json"] = "--json               Irteera JSON formatuan";
            m["opt_csv"] = "--csv                Irteera CSV formatuan";
            m["opt_limit"] = "--limit <n>          Gehienezko emaitzak (0 = denak)";
            m["opt_province"] = "--province <izena>   Iragazi probintziaren arabera";
            m["opt_town"] = "--town <izena>       Iragazi udalerriaren arabera";
            m["opt_output"] = "--output <fitxategia> Irteera-fitxategia";
            m["opt_format"] = "--format json|csv    Esportazio-formatua";
            m["opt_what"] = "--what stores|people|all  Zer esportatu";
            m["label_id"] = "ID";
            m["label_name"] = "Izena";
            m["label_address"] = "Helbidea";
            m["label_town"] = "Udalerria";
            m["label_province"] = "Probintzia";
            m["label_zip"] = "Posta-kodea";
            m["label_phone"] = "Telefonoa";
            m["label_email"] = "Helbide elektronikoa";
            m["label_map"] = "Mapa";
            m["label_role"] = "Kargua";
            m["label_org"] = "Erakundea";
            m["label_category"] = "Kategoria";
            m["label_source"] = "Iturria";
            m["label_updated"] = "Eguneratuta";
            m["label_web"] = "Webgunea";
            m["label_web_pt"] = "Portugalgo webgunea";
            m["label_registry"] = "Erregistroa";
            m["label_founded"] = "Sortua";
            m["label_sector"] = "Sektorea";
            m["label_privacy"] = "Pribatutasun-emaila";
            m["label_legal"] = "Izen soziala";
            m["label_nif"] = "IFZ";
            m["label_company"] = "Izen komertziala";
            m["label_social"] = "Sare sozialak";
            m["label_sources"] = "Iturriak";
            m["label_brochure"] = "Folletoa";
            m["label_slug"] = "Slug";
            m["label_coords"] = "Koordenatuak";
            m["results_for"] = "\"{query}\" bilaketaren emaitzak";
            m["showing"] = "{n} erakusten";
            m["more"] = "... eta {n} gehiago. Erabili --limit 0 denak ikusteko.";
            m["no_results"] = "Ez dago emaitzarik.";
            m["people_title"] = "Erreferentziazko pertsonak";
            m["contact_people"] = "Erreferentziazko pertsonak ({n})";
            m["provinces_title"] = "Probintziak";
            m["stats_generated"] = "Sortuta";
            m["stats_source"] = "Iturria";
            m["stats_origin"] = "Hemendik kargatuta";
            m["stats_stores"] = "Dendak";
            m["stats_provinces"] = "Probintziak";
            m["stats_towns"] = "Udalerriak";
            m["stats_platforms"] = "Plataforma logistikoak";
            m["stats_people"] = "Erreferentziazko pertsonak";
            m["stats_top"] = "Probintzia nagusiak:";
            m["export_ok"] = "Esportatuta: {path}";
            m["update_start"] = "Dendak deskargatzen coviran.es-etik...";
            m["update_ok"] = "{n} denda eguneratuta → {path}";
            m["update_fail"] = "Ezin izan da datua eguneratu";
            m["err_unknown_command"] = "Komando ezezaguna: {cmd}";
            m["err_missing_query"] = "Bilaketa-testua edo probintzia/udalerri iragazkia eman behar duzu.";
            m["err_not_found"] = "Ez da dendarik aurkitu: \"{query}\"";
            m["err_bad_id"] = "Denda-ID bat eman behar duzu.";
            m["err_data"] = "Datu-multzoa ez da aurkitu. Bilatutako lekuak: {paths}";
            m["usage_hint"] = "Exekutatu 'paginas-amarillas-coviran laguntza' laguntza lortzeko.";
            m["version_label"] = "Bertsioa";
        }
        else if (lang == "ast")
        {
            m["app_title"] = "Páxines Amarilles de la Empresa Covirán";
            m["help_title"] = "Covirán · datos de contautu y persones de referencia";
            m["help_usage"] = "Usu: paginas-amarillas-coviran <comandu> [testu] [opciones]";
            m["help_commands"] = "Comandos";
            m["help_options"] = "Opciones";
            m["help_examples"] = "Exemplos";
            m["cmd_search"] = "buscar <testu>       Buscar tiendes por nome, direición, conceyu...";
            m["cmd_contact"] = "contautu             Datos de contautu y direición de la empresa";
            m["cmd_people"] = "persones [testu]     Buscar persones de referencia";
            m["cmd_show"] = "ficha <id>           Amosar una tienda por ID";
            m["cmd_provinces"] = "provincies           Tiendes por provincia";
            m["cmd_stats"] = "estadístiques        Estadístiques del conxuntu de datos";
            m["cmd_export"] = "esportar             Esportar a JSON o CSV";
            m["cmd_update"] = "actualizar           Anovar tiendes dende coviran.es";
            m["cmd_help"] = "ayuda                Esta aida";
            m["cmd_version"] = "versión              Versión";
            m["opt_lang"] = "--lang es|en|eu|ast  Llingua de la interfaz";
            m["opt_data"] = "--data <ficheru>     Otru conxuntu JSON de datos";
            m["opt_json"] = "--json               Salida JSON";
            m["opt_csv"] = "--csv                Salida CSV";
            m["opt_limit"] = "--limit <n>          Máximu de resultaos (0 = toes)";
            m["opt_province"] = "--province <nome>    Filtrar por provincia";
            m["opt_town"] = "--town <nome>        Filtrar por conceyu";
            m["opt_output"] = "--output <ficheru>   Ficheru de salida";
            m["opt_format"] = "--format json|csv    Formatu d'esportación";
            m["opt_what"] = "--what stores|people|all  Qué esportar";
            m["label_id"] = "ID";
            m["label_name"] = "Nome";
            m["label_address"] = "Direición";
            m["label_town"] = "Conceyu";
            m["label_province"] = "Provincia";
            m["label_zip"] = "Códigu postal";
            m["label_phone"] = "Teléfonu";
            m["label_email"] = "Corréu";
            m["label_map"] = "Mapa";
            m["label_role"] = "Cargu";
            m["label_org"] = "Organización";
            m["label_category"] = "Categoría";
            m["label_source"] = "Fonte";
            m["label_updated"] = "Actualizáu";
            m["label_web"] = "Web";
            m["label_web_pt"] = "Web de Portugal";
            m["label_registry"] = "Rexistru";
            m["label_founded"] = "Fundada";
            m["label_sector"] = "Sector";
            m["label_privacy"] = "Corréu de privacidá";
            m["label_legal"] = "Nome llegal";
            m["label_nif"] = "NIF";
            m["label_company"] = "Nome comercial";
            m["label_social"] = "Redes sociales";
            m["label_sources"] = "Fontes";
            m["label_brochure"] = "Folleto";
            m["label_slug"] = "Slug";
            m["label_coords"] = "Coordenaes";
            m["results_for"] = "Resultaos pa \"{query}\"";
            m["showing"] = "amosando {n}";
            m["more"] = "... y {n} más. Usa --limit 0 pa velo too.";
            m["no_results"] = "Nun hai resultaos.";
            m["people_title"] = "Persones de referencia";
            m["contact_people"] = "Persones de referencia ({n})";
            m["provinces_title"] = "Provincies";
            m["stats_generated"] = "Xeneráu";
            m["stats_source"] = "Fonte";
            m["stats_origin"] = "Cargáu dende";
            m["stats_stores"] = "Tiendes";
            m["stats_provinces"] = "Provincies";
            m["stats_towns"] = "Conceyos";
            m["stats_platforms"] = "Plataformes loxístiques";
            m["stats_people"] = "Persones de referencia";
            m["stats_top"] = "Provincies principales:";
            m["export_ok"] = "Esportáu a {path}";
            m["update_start"] = "Descargando tiendes de coviran.es...";
            m["update_ok"] = "{n} tiendes anovaes → {path}";
            m["update_fail"] = "Nun se pudo anovar los datos";
            m["err_unknown_command"] = "Comandu desconocíu: {cmd}";
            m["err_missing_query"] = "Tienes d'indicar un testu de busca o un filtru de provincia/conceyu.";
            m["err_not_found"] = "Nun s'atopó nenguna tienda pa \"{query}\"";
            m["err_bad_id"] = "Tienes d'indicar un ID de tienda.";
            m["err_data"] = "Nun s'atopó'l conxuntu de datos. Buscóse en: {paths}";
            m["usage_hint"] = "Executa 'paginas-amarillas-coviran ayuda' pa más aida.";
            m["version_label"] = "Versión";
        }
        else
        {
            m["app_title"] = AppName;
            m["help_title"] = "Covirán · datos de contacto y personas de referencia";
            m["help_usage"] = "Uso: paginas-amarillas-coviran <comando> [texto] [opciones]";
            m["help_commands"] = "Comandos";
            m["help_options"] = "Opciones";
            m["help_examples"] = "Ejemplos";
            m["cmd_search"] = "buscar <texto>       Busca tiendas por nombre, dirección, municipio...";
            m["cmd_contact"] = "contacto             Datos de contacto y dirección de la empresa";
            m["cmd_people"] = "personas [texto]     Busca personas de referencia";
            m["cmd_show"] = "ficha <id>           Muestra una tienda por ID";
            m["cmd_provinces"] = "provincias           Tiendas por provincia";
            m["cmd_stats"] = "estadisticas         Estadísticas del conjunto de datos";
            m["cmd_export"] = "exportar             Exporta a JSON o CSV";
            m["cmd_update"] = "actualizar           Refresca las tiendas desde coviran.es";
            m["cmd_help"] = "ayuda                Esta ayuda";
            m["cmd_version"] = "version              Versión";
            m["opt_lang"] = "--lang es|en|eu|ast  Idioma de la interfaz";
            m["opt_data"] = "--data <fichero>     Conjunto JSON de datos alternativo";
            m["opt_json"] = "--json               Salida JSON";
            m["opt_csv"] = "--csv                Salida CSV";
            m["opt_limit"] = "--limit <n>          Máximo de resultados (0 = todos)";
            m["opt_province"] = "--province <nombre>  Filtra por provincia";
            m["opt_town"] = "--town <nombre>      Filtra por municipio";
            m["opt_output"] = "--output <fichero>   Fichero de salida";
            m["opt_format"] = "--format json|csv    Formato de exportación";
            m["opt_what"] = "--what stores|people|all  Qué exportar";
            m["label_id"] = "ID";
            m["label_name"] = "Nombre";
            m["label_address"] = "Dirección";
            m["label_town"] = "Municipio";
            m["label_province"] = "Provincia";
            m["label_zip"] = "Código postal";
            m["label_phone"] = "Teléfono";
            m["label_email"] = "Email";
            m["label_map"] = "Mapa";
            m["label_role"] = "Cargo";
            m["label_org"] = "Organización";
            m["label_category"] = "Categoría";
            m["label_source"] = "Fuente";
            m["label_updated"] = "Actualizado";
            m["label_web"] = "Web";
            m["label_web_pt"] = "Web de Portugal";
            m["label_registry"] = "Registro";
            m["label_founded"] = "Fundada";
            m["label_sector"] = "Sector";
            m["label_privacy"] = "Email de privacidad";
            m["label_legal"] = "Razón social";
            m["label_nif"] = "NIF";
            m["label_company"] = "Nombre comercial";
            m["label_social"] = "Redes sociales";
            m["label_sources"] = "Fuentes";
            m["label_brochure"] = "Folleto";
            m["label_slug"] = "Slug";
            m["label_coords"] = "Coordenadas";
            m["results_for"] = "Resultados para \"{query}\"";
            m["showing"] = "mostrando {n}";
            m["more"] = "... y {n} más. Usa --limit 0 para ver todos.";
            m["no_results"] = "No hay resultados.";
            m["people_title"] = "Personas de referencia";
            m["contact_people"] = "Personas de referencia ({n})";
            m["provinces_title"] = "Provincias";
            m["stats_generated"] = "Generado";
            m["stats_source"] = "Fuente";
            m["stats_origin"] = "Cargado desde";
            m["stats_stores"] = "Tiendas";
            m["stats_provinces"] = "Provincias";
            m["stats_towns"] = "Municipios";
            m["stats_platforms"] = "Plataformas logísticas";
            m["stats_people"] = "Personas de referencia";
            m["stats_top"] = "Provincias principales:";
            m["export_ok"] = "Exportado a {path}";
            m["update_start"] = "Descargando tiendas desde coviran.es...";
            m["update_ok"] = "{n} tiendas actualizadas → {path}";
            m["update_fail"] = "No se pudieron actualizar los datos";
            m["err_unknown_command"] = "Comando desconocido: {cmd}";
            m["err_missing_query"] = "Debes indicar un texto de búsqueda o un filtro de provincia/municipio.";
            m["err_not_found"] = "No se encontró ninguna tienda para \"{query}\"";
            m["err_bad_id"] = "Debes indicar un ID de tienda.";
            m["err_data"] = "No se encontró el conjunto de datos. Buscado en: {paths}";
            m["usage_hint"] = "Ejecuta 'paginas-amarillas-coviran ayuda' para obtener ayuda.";
            m["version_label"] = "Versión";
        }
        return m;
    }

    static void PrintHelp()
    {
        Console.WriteLine(T["app_title"] + " · v" + Version);
        Console.WriteLine(T["help_title"]);
        Console.WriteLine();
        Console.WriteLine(T["help_usage"]);
        Console.WriteLine();
        Console.WriteLine(T["help_commands"]);
        foreach (string key in new[]
                 {
                     "cmd_search", "cmd_contact", "cmd_people", "cmd_show",
                     "cmd_provinces", "cmd_stats", "cmd_export", "cmd_update",
                     "cmd_help", "cmd_version",
                 })
            Console.WriteLine("  " + T[key]);
        Console.WriteLine();
        Console.WriteLine(T["help_options"]);
        foreach (string key in new[]
                 {
                     "opt_lang", "opt_data", "opt_json", "opt_csv", "opt_limit",
                     "opt_province", "opt_town", "opt_output", "opt_format", "opt_what",
                 })
            Console.WriteLine("  " + T[key]);
        Console.WriteLine();
        Console.WriteLine(T["help_examples"]);
        Console.WriteLine("  paginas-amarillas-coviran buscar supermercado --province Granada --limit 5");
        Console.WriteLine("  paginas-amarillas-coviran buscar 958 --json");
        Console.WriteLine("  paginas-amarillas-coviran personas \"Esteban\"");
        Console.WriteLine("  paginas-amarillas-coviran ficha 5771");
        Console.WriteLine("  paginas-amarillas-coviran exportar --format csv --output tiendas.csv");
        Console.WriteLine("  paginas-amarillas-coviran --lang eu bilatu Granada");
        Console.WriteLine();
        Console.WriteLine("Datos: https://www.coviran.es/shops · Uso informativo.");
    }
}
