#!/usr/bin/env python3
"""Genera data/coviran.json a partir de fuentes públicas de Covirán.

Fuentes:
  - https://www.coviran.es/shops  (localizador de tiendas: nombre, dirección,
    teléfono, email, coordenadas)
  - https://www.coviran.es/about   (plataformas logísticas y personas responsables)
  - https://www.coviran.es/contact (teléfono y email de atención al cliente)
  - https://www.coviran.es/legal   (razón social, NIF y domicilio social)
  - Notas de prensa de coviran.es  (presidencia y comité de dirección)

Uso:
  python3 tools/build_dataset.py                 # descarga las fuentes
  python3 tools/build_dataset.py --offline DIR   # usa HTML ya descargado en DIR
  python3 tools/build_dataset.py --out data/coviran.json
"""

from __future__ import annotations

import argparse
import datetime as dt
import html as html_lib
import json
import re
import sys
import unicodedata
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_OUT = ROOT / "data" / "coviran.json"

SHOPS_URL = "https://www.coviran.es/shops"
ABOUT_URL = "https://www.coviran.es/about"
CONTACT_URL = "https://www.coviran.es/contact"
LEGAL_URL = "https://www.coviran.es/legal"

PRESS_LEADERSHIP = (
    "https://www.coviran.es/blog/la-asamblea-general-de-coviran-aprueba-las-"
    "cuentas-anuales-de-2025-y-renueva-su-consejo-rector-para-los-proximos-"
    "cuatro-anos"
)
PRESS_COMMITTEE = (
    "https://www.coviran.es/blog/coviran-refuerza-cupula-directiva-65-"
    "aniversario-ampliacion-comite-direccion"
)

USER_AGENT = (
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0 Safari/537.36 "
    "paginas-amarillas-coviran/1.0"
)

# Provincias españolas + distritos de Portugal + territorios presentes en la web.
CANONICAL_PROVINCES = [
    "A Coruña", "Álava", "Albacete", "Alicante/Alacant", "Almería", "Asturias",
    "Ávila", "Badajoz", "Barcelona", "Bizkaia", "Burgos", "Cáceres", "Cádiz",
    "Cantabria", "Castellón/Castelló", "Ceuta", "Ciudad Real", "Córdoba",
    "Cuenca", "Girona", "Gipuzkoa", "Granada", "Guadalajara", "Huelva",
    "Huesca", "Jaén", "La Rioja", "Las Palmas", "León", "Lleida", "Lugo",
    "Madrid", "Málaga", "Melilla", "Murcia", "Navarra", "Ourense", "Palencia",
    "Pontevedra", "Salamanca", "Santa Cruz de Tenerife", "Segovia", "Sevilla",
    "Soria", "Tarragona", "Teruel", "Toledo", "Valencia/València", "Valladolid",
    "Zamora", "Zaragoza",
    # Portugal
    "Aveiro", "Beja", "Braga", "Bragança", "Castelo Branco", "Coimbra", "Évora",
    "Faro", "Guarda", "Leiria", "Lisboa", "Portalegre", "Porto", "Santarém",
    "Setúbal", "Viana do Castelo", "Vila Real", "Viseu",
    # Otros territorios
    "Gibraltar", "Bioko Norte",
]

PROVINCE_ALIASES = {
    "ARABA/ALAVA": "Álava",
    "ALAVA": "Álava",
    "ALICANTE": "Alicante/Alacant",
    "ASTURIAS (PRINCIPADO DE)": "Asturias",
    "BIZKAIA - VIZCAYA": "Bizkaia",
    "VIZCAYA": "Bizkaia",
    "CASTELLON": "Castellón/Castelló",
    "CASTELLON / CASTELLO": "Castellón/Castelló",
    "CORUNA (A)": "A Coruña",
    "A CORUNA": "A Coruña",
    "CORUNA, A": "A Coruña",
    "GIPUZKOA / GUIPUZCOA": "Gipuzkoa",
    "GUIPUZCOA": "Gipuzkoa",
    "LA RIOJA": "La Rioja",
    "VALENCIA": "Valencia/València",
    "VALENCIA/VALENCIA": "Valencia/València",
    "VALENCIA/VALÈNCIA": "Valencia/València",
}

SMALL_WORDS = {
    "de", "del", "la", "las", "los", "y", "e", "el", "en", "a", "al", "da",
    "das", "do", "dos", "di", "du", "van", "von", "der", "den",
}


def strip_accents(value: str) -> str:
    value = unicodedata.normalize("NFKD", value)
    return "".join(ch for ch in value if not unicodedata.combining(ch))


def norm_key(value: str) -> str:
    value = strip_accents(value or "").upper().strip()
    value = re.sub(r"\s+", " ", value)
    return value


PROVINCE_LOOKUP: dict[str, str] = {}
for _p in CANONICAL_PROVINCES:
    PROVINCE_LOOKUP[norm_key(_p)] = _p
    PROVINCE_LOOKUP[norm_key(_p).replace("/", " / ")] = _p
for _alias, _canon in PROVINCE_ALIASES.items():
    PROVINCE_LOOKUP[norm_key(_alias)] = _canon


def title_case(value: str) -> str:
    """Título en español que respeta partículas (de, la, los...)."""
    value = re.sub(r"\s+", " ", (value or "").strip())
    if not value:
        return ""
    if not value.isupper():
        return value
    parts = re.split(r"([\s\-/()]+)", value.lower())
    out: list[str] = []
    cap_next = True
    for part in parts:
        if not part:
            continue
        if re.fullmatch(r"[\s\-/()]+", part):
            out.append(part)
            cap_next = True
            continue
        if cap_next:
            out.append(part[:1].upper() + part[1:])
            cap_next = False
        elif part in SMALL_WORDS:
            out.append(part)
        else:
            out.append(part[:1].upper() + part[1:])
    return "".join(out)


def canonical_province(value: str) -> str:
    key = norm_key(value)
    if key in PROVINCE_LOOKUP:
        return PROVINCE_LOOKUP[key]
    if key in {norm_key(x) for x in CANONICAL_PROVINCES}:
        return next(x for x in CANONICAL_PROVINCES if norm_key(x) == key)
    return title_case(value)


def fetch(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=60) as response:
        charset = response.headers.get_content_charset() or "utf-8"
        return response.read().decode(charset, errors="replace")


def rsc_payload(document: str) -> str:
    """Reconstruye el flujo RSC (React Server Components) incrustado en el HTML."""
    chunks = re.findall(
        r'self\.__next_f\.push\(\[1,("(?:[^"\\]|\\.)*")\]\)', document
    )
    return "".join(json.loads(chunk) for chunk in chunks)


def json_array_after(payload: str, key: str) -> list:
    marker = f'"{key}":['
    index = payload.find(marker)
    if index < 0:
        raise ValueError(f"No se encontró el array JSON '{key}'")
    start = index + len(marker) - 1
    value, _ = json.JSONDecoder().raw_decode(payload[start:])
    return value


def rsc_references(payload: str) -> dict[str, str]:
    """Resuelve referencias del tipo 4a:T64f,texto del flujo RSC."""
    refs: dict[str, str] = {}
    pattern = re.compile(r"(?<![0-9a-f])([0-9a-f]{1,4}):T([0-9a-f]+),")
    for match in pattern.finditer(payload):
        length = int(match.group(2), 16)
        refs[match.group(1)] = payload[match.end():match.end() + length]
    return refs


def resolve(value, refs: dict[str, str]):
    if isinstance(value, str) and value.startswith("$"):
        return refs.get(value[1:], "")
    return value


def html_to_text(value: str) -> str:
    value = re.sub(r"<br\s*/?>", "\n", value or "", flags=re.I)
    value = re.sub(r"</(?:p|div|li|tr)>", "\n", value, flags=re.I)
    value = re.sub(r"<[^>]+>", " ", value)
    value = html_lib.unescape(value)
    value = value.replace("\xa0", " ")
    lines = [re.sub(r"[ \t]+", " ", line).strip() for line in value.splitlines()]
    return "\n".join(line for line in lines if line)


def parse_responsibles(raw: str) -> list[dict[str, str]]:
    text = html_to_text(raw)
    people: list[dict[str, str]] = []
    seen: set[tuple[str, str]] = set()
    for line in text.splitlines():
        line = line.strip(" :\u00a0")
        if not line or ":" not in line:
            continue
        role, name = line.split(":", 1)
        role = re.sub(r"\s+", " ", role).strip(" :\u00a0")
        name = re.sub(r"\s+", " ", name).strip(" :\u00a0,;")
        if not name or len(name) > 90:
            continue
        if re.search(r"horario|tel[eé]fono|fax|pedidos|registro", role, re.I):
            continue
        if re.fullmatch(r"[\d\s./-]+", name):
            continue
        key = (role.lower(), name.lower())
        if key in seen:
            continue
        seen.add(key)
        people.append({"name": name, "role": role})
    return people


def parse_phones(raw: str) -> list[str]:
    text = html_to_text(raw)
    found = re.findall(r"\+?\d[\d\s().-]{5,}\d", text)
    phones: list[str] = []
    for phone in found:
        phone = re.sub(r"\s+", " ", phone).strip(" .-")
        digits = re.sub(r"\D", "", phone)
        if len(digits) < 9 or phone == "0":
            continue
        if phone not in phones:
            phones.append(phone)
    return phones


def build_stores(document: str) -> list[dict]:
    payload = rsc_payload(document)
    raw = json_array_after(payload, "shops")
    stores: list[dict] = []
    for item in raw:
        location = item.get("location") or {}
        phones: list[str] = []
        for entry in item.get("phone") or []:
            phone = str((entry or {}).get("phone") or "").strip()
            if phone and phone != "0" and phone not in phones:
                phones.append(phone)
        email = (item.get("email") or "").strip()
        stores.append(
            {
                "id": int(item["id"]),
                "name": (item.get("name") or "").strip(),
                "address": (item.get("address") or "").strip(),
                "town": title_case((item.get("town") or "").strip()),
                "province": canonical_province(item.get("province") or ""),
                "zip": (item.get("zip_code") or "").strip(),
                "phones": phones,
                "email": email,
                "slug": item.get("slug"),
                "brochure": item.get("brochure"),
                "lat": location.get("latitude"),
                "lon": location.get("longitude"),
            }
        )
    stores.sort(key=lambda s: (strip_accents(s["name"]).lower(), s["id"]))
    return stores


def build_platforms(document: str) -> list[dict]:
    payload = rsc_payload(document)
    refs = rsc_references(payload)
    raw = json_array_after(payload, "platformRecords")
    platforms: list[dict] = []
    for item in raw:
        name = (item.get("name") or "").strip()
        if not name or name.upper() == "SIN DEFINIR":
            continue
        address = html_to_text(resolve(item.get("address"), refs))
        contact = resolve(item.get("contact"), refs)
        responsible = parse_responsibles(resolve(item.get("responsible_person"), refs))
        zone = (item.get("zone") or {}).get("name") or ""
        latitude = item.get("latitude")
        longitude = item.get("longitude")
        platforms.append(
            {
                "id": str(item.get("location_id") or ""),
                "name": title_case(name),
                "zone": zone,
                "address": address.replace("\n", ", "),
                "phones": parse_phones(contact),
                "lat": float(latitude) if latitude not in (None, "") else None,
                "lon": float(longitude) if longitude not in (None, "") else None,
                "responsible": responsible,
                "source": ABOUT_URL,
            }
        )
    platforms.sort(key=lambda p: (strip_accents(p["name"]).lower(), p["id"]))
    return platforms


def leadership() -> list[dict]:
    phone = "+34 958 808 300"
    email = "atencionalcliente@coviran.es"
    people = [
        ("José Antonio Benito", "Presidente del Consejo Rector", PRESS_LEADERSHIP,
         "2026-06-20"),
        ("Esteban Gutiérrez", "Director General", PRESS_COMMITTEE, "2026-01-20"),
        ("Luis Miguel Sánchez", "Director Comercial y de Compras", PRESS_COMMITTEE,
         "2026-01-20"),
        ("Verónica Guerrero", "Directora de Personas y Organización", PRESS_COMMITTEE,
         "2026-01-20"),
        ("Juan Alfonso Martín", "Director Financiero", PRESS_COMMITTEE, "2026-01-20"),
        ("José María Buendía", "Director TIC", PRESS_COMMITTEE, "2026-01-20"),
        ("Francisco Jesús Joyanes", "Director de Logística", PRESS_COMMITTEE,
         "2026-01-20"),
        ("Juan Jesús Martínez", "Director del Canal de Proximidad", PRESS_COMMITTEE,
         "2026-01-20"),
    ]
    return [
        {
            "name": name,
            "role": role,
            "organization": "Covirán",
            "category": "Dirección",
            "phone": phone,
            "email": email,
            "source": source,
            "updated": updated,
        }
        for name, role, source, updated in people
    ]


def build_people(platforms: list[dict], leaders: list[dict]) -> list[dict]:
    platform_people: list[dict] = []
    seen = {(p["name"].lower(), p["role"].lower(), p["organization"].lower()) for p in leaders}
    for platform in platforms:
        for responsible in platform["responsible"]:
            key = (
                responsible["name"].lower(),
                responsible["role"].lower(),
                platform["name"].lower(),
            )
            if key in seen:
                continue
            seen.add(key)
            platform_people.append(
                {
                    "name": responsible["name"],
                    "role": responsible["role"],
                    "organization": f"Plataforma Logística {platform['name']}",
                    "category": "Plataforma logística",
                    "phone": ", ".join(platform["phones"]),
                    "email": "",
                    "source": platform["source"],
                    "updated": "",
                }
            )
    platform_people.sort(
        key=lambda p: (
            strip_accents(p["organization"]).lower(),
            strip_accents(p["name"]).lower(),
            strip_accents(p["role"]).lower(),
        )
    )
    return list(leaders) + platform_people


def company_data() -> dict:
    return {
        "display_name": "Covirán",
        "legal_name": "COVIRAN, S.COOP.AND.",
        "nif": "F18004937",
        "registry": "Libro de Sociedades Cooperativas Andaluzas, clave y número GR RCA 68",
        "address": "Carretera Nacional 432 Badajoz-Granada, Km. 431, 18230 Atarfe (Granada), España",
        "headquarters": "Atarfe (Granada), España",
        "phone": "+34 958 808 300",
        "email": "atencionalcliente@coviran.es",
        "privacy_email": "tratamientodedatos@coviran.es",
        "website": "https://www.coviran.es",
        "website_pt": "https://www.coviran.pt",
        "founded": 1961,
        "sector": "Distribución alimentaria · cooperativa de detallistas",
        "social": {
            "x": "https://twitter.com/Coviran",
            "facebook": "https://www.facebook.com/coviran",
            "instagram": "https://www.instagram.com/coviran.es/",
            "linkedin": "https://www.linkedin.com/company/coviran",
            "youtube": "https://www.youtube.com/coviran",
        },
        "sources": [CONTACT_URL, LEGAL_URL, ABOUT_URL],
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--offline",
        metavar="DIR",
        help="Directorio con shops.html y about.html ya descargados",
    )
    parser.add_argument("--out", default=str(DEFAULT_OUT), help="Fichero JSON de salida")
    args = parser.parse_args()

    if args.offline:
        cache = Path(args.offline)
        shops_html = (cache / "shops.html").read_text(encoding="utf-8")
        about_html = (cache / "about.html").read_text(encoding="utf-8")
    else:
        print("Descargando localizador de tiendas…", file=sys.stderr)
        shops_html = fetch(SHOPS_URL)
        print("Descargando información corporativa…", file=sys.stderr)
        about_html = fetch(ABOUT_URL)

    stores = build_stores(shops_html)
    platforms = build_platforms(about_html)
    leaders = leadership()
    people = build_people(platforms, leaders)

    provinces = sorted({store["province"] for store in stores})
    towns = {(store["province"], store["town"]) for store in stores}

    dataset = {
        "meta": {
            "name": "Páginas Amarillas de la Empresa Covirán",
            "program": "paginas-amarillas-coviran",
            "version": "1.0.0",
            "generated_at": dt.datetime.now(dt.timezone.utc)
            .replace(microsecond=0)
            .isoformat()
            .replace("+00:00", "Z"),
            "source": SHOPS_URL,
            "source_secondary": ABOUT_URL,
            "source_contact": CONTACT_URL,
            "source_legal": LEGAL_URL,
            "sources": [SHOPS_URL, ABOUT_URL, CONTACT_URL, LEGAL_URL,
                        PRESS_LEADERSHIP, PRESS_COMMITTEE],
            "license": "Datos públicos de la web de Covirán; uso informativo.",
            "counts": {
                "stores": len(stores),
                "provinces": len(provinces),
                "towns": len(towns),
                "platforms": len(platforms),
                "people": len(people),
            },
        },
        "company": company_data(),
        "leadership": leaders,
        "platforms": platforms,
        "people": people,
        "stores": stores,
    }

    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(
        json.dumps(dataset, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )
    print(
        f"OK · {len(stores)} tiendas · {len(provinces)} provincias · "
        f"{len(platforms)} plataformas · {len(people)} personas → {out}",
        file=sys.stderr,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
