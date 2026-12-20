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

---

## Aviso legal

- **Carácter no oficial:** Este proyecto es una iniciativa ciudadana e informativa, sin vinculación con la administración, organismo o empresa cuyos datos se recopilan. No es un canal oficial de atención ni de tramitación.
- **Veracidad y actualización:** Los datos proceden de fuentes públicas y oficiales cuando así se indica, pero pueden contener errores o quedar desactualizados sin previo aviso. Verifica siempre la información en la fuente oficial antes de cualquier uso oficial o relevante.
- **Datos personales:** Solo se incluyen datos de contacto públicos (cargos, teléfonos de centralita/servicios y webs institucionales). Si eres una persona afectada y quieres solicitar la corrección, actualización o eliminación de tus datos, abre un *issue* en este repositorio o contacta con la persona titular del proyecto. El tratamiento se realiza conforme al Reglamento (UE) 2016/679 (RGPD) y la Ley Orgánica 3/2018 (LOPDGDD).
- **Propiedad intelectual y reutilización:** El código se distribuye bajo la licencia indicada en `LICENSE`, si existe. Los datos y contenidos de terceros pertenecen a sus respectivos titulares y deben reutilizarse respetando las condiciones publicadas por cada fuente (por ejemplo, términos de *open data* o licencia ODbL cuando proceda).
- **Responsabilidad:** La persona autora no responde del uso que se haga de la información ni de los daños derivados de decisiones tomadas basándose en ella, ni de los contenidos de los sitios enlazados. El uso de este proyecto implica aceptar este aviso.
- **Emergencias y envío de currículums:** No utilices los teléfonos, correos electrónicos ni direcciones de este directorio para casos de emergencia ni para enviar tu currículum al departamento de recursos humanos de ningún organismo o empresa. En caso de emergencia llama al 112 o contacta directamente con el servicio oficial correspondiente, y para enviar tu currículum utiliza únicamente los canales oficiales de empleo de cada organismo o empresa. Este proyecto es solo un directorio informativo y no es un canal oficial de atención, tramitación ni selección de personal.

<!-- email-linkedin-v1.1.0 -->
## Búsqueda por correo y LinkedIn (v1.1.0, 2026-12-13)

Todas las bases de datos de esta serie aceptan búsqueda por correo electrónico y por cuenta de LinkedIn. Herramienta común sin dependencias:

```bash
python3 buscar_contactos.py --email texto
python3 buscar_contactos.py --linkedin empresa
python3 buscar_contactos.py --con-email
python3 buscar_contactos.py --con-linkedin
```

La columna `email_verificacion` indica el estado de cada correo (`ok_mx`, `sintaxis_ok_sin_mx`, `sintaxis_invalida`, `sin_correo_publicado`) y la columna `linkedin` contiene la página corporativa verificada cuando existe. Detalle por repositorio: `VERIFICACION_EMAIL_LINKEDIN_2026-12-13.md`.

---

## Versión para Linux de bajos recursos / equipos antiguos (release aparte)

Se publica una release separada **`v2026.12.20-lowres`** pensada para equipos con pocos recursos o hardware antiguo.

### Qué incluye (cuando aplica)
- `*-lowres-linux-x86_64.zip` / `.tar.gz`: paquete portable para Linux (incluye scripts `.py`/`.sh`, `.jar` Java si existe, y datos). Funciona en PCs antiguos con Linux 32/64-bit y pocos recursos.
- `*_lowres_amd64.deb`: paquete Debian/Ubuntu (amd64) que instala el contenido en `/opt/<app>/` y un lanzador en `/usr/local/bin/`.
- Para repos con Java: se incluye JAR ejecutable (`java -jar ...`) compatible con JRE 8+ (apto para equipos antiguos).
- Para repos con Python: script ejecutable con Python 3 (sin dependencias pesadas).
- Para repos con .NET: se incluye código fuente y se recomienda la build framework-dependent para bajo consumo; binarios self-contained solo en arquitecturas soportadas.

### Recomendaciones para equipos antiguos / bajos recursos
- Linux: usar el `.deb` o el `.tar.gz` portable. Preferir el JAR/script (mínimo consumo de RAM).
- Windows antiguo: usar el `.jar` con JRE 8+ o el `.exe` si se incluye.
- Evitar ejecutar varias búsquedas en paralelo; usar `--help` para opciones de límite.
- No requiere GPU ni servicios en segundo plano.
