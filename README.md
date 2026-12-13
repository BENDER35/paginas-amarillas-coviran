# Páginas Amarillas de la Empresa Covirán

## Programa: paginas-amarillas-coviran

### Versión Linux (Java)
La versión para Linux/Java se encuentra en el directorio `linux/`. Requiere Java 10+.

#### Compilación y ejecución
```bash
# Desde la raíz del proyecto
cd paginas_amarillas_coviran

# Compilar el proyecto Java
javac --release 17 -encoding UTF-8 -d /tmp/opencode/coviran-java linux/src/es/coviran/paginasamarillas/CoviranApp.java

# Ejecutar
java -cp /tmp/opencode/coviran-java es.coviran.paginasamarillas.CoviranApp <comando> [opciones]
```

#### Comandos disponibles
- `version` - Muestra la versión del programa
- `help` - Muestra esta ayuda
- `buscar <texto>` o `search <texto>` - Busca tiendas por nombre, dirección, teléfono, etc.
- `contacto` o `contact` - Muestra datos de contacto de la empresa y personas de referencia
- `personas [texto]` o `people [texto]` - Busca personas de referencia
- `ficha <id>` o `show <id>` - Muestra los detalles de una tienda por su ID
- `provincias` o `provinces` - Lista tiendas por provincia
- `estadisticas` o `stats` - Muestra estadísticas del conjunto de datos
- `exportar` o `export` - Exporta datos a JSON o CSV
- `actualizar` o `update` - Actualiza los datos desde coviran.es
- `--lang es|en|eu|ast` - Idioma de la interfaz (español, inglés, euskera, asturiano)

#### Ejemplos
```bash
# Buscar tiendas en Madrid (mostrando 3)
java -cp /tmp/opencode/coviran-java es.coviran.paginasamarillas.CoviranApp buscar madrid --limit 3

# Buscar por teléfono 958
java -cp /tmp/opencode/coviran-java es.coviran.paginasamarillas.CoviranApp buscar 958 --json

# Ver personas de referencia
java -cp /tmp/opencode/coviran-java es.coviran.paginasamarillas.CoviranApp personas Esteban

# Exportar a CSV
java -cp /tmp/opencode/coviran-java es.coviran.paginasamarillas.CoviranApp exportar --format csv --output tiendas.csv

# Actualizar datos (en seco, solo muestra qué se descargaría)
java -cp /tmp/opencode/coviran-java es.coviran.paginasamarillas.CoviranApp actualizar --dry-run

# Con idioma euskera
java -cp /tmp/opencode/coviran-java es.coviran.paginasamarillas.CoviranApp --lang eu bilatu Granada
```

### Versión Windows (.NET)
La versión para Windows/.NET se encuentra en el directorio `windows/`. Requiere .NET 10.

#### Compilación y ejecución
```bash
cd paginas_amarillas_coviran

# Compilar
dotnet build windows/src/PaginasAmarillasCoviran/PaginasAmarillasCoviran.csproj -c Release

# Ejecutar
dotnet run --project windows/src/PaginasAmarillasCoviran/PaginasAmarillasCoviran.csproj <comando> [opciones]
```

#### Ejemplos
```bash
# Buscar tiendas en Madrid
dotnet run --project windows/src/PaginasAmarillasCoviran/PaginasAmarillasCoviran.csproj buscar madrid --limit 5

# Contacto y personas
dotnet run --project windows/src/PaginasAmarillasCoviran/PaginasAmarillasCoviran.csproj contacto

# Exportar
dotnet run --project windows/src/PaginasAmarillasCoviran/PaginasAmarillasCoviran.csproj exportar --format csv --output tiendas.csv
```

### Datos
Los datos se descargan automáticamente desde https://www.coviran.es/shops y https://www.coviran.es/about.
El dataset generado se guarda en `data/coviran.json` con:
- 2287 tiendas en 53 provincias
- 28 plataformas logísticas
- 105 personas de referencia
- Datos de contacto corporativo

### Licencia
Datos públicos de la web de Covirán; uso informativo.