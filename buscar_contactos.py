#!/usr/bin/env python3
"""Buscador universal por correo electronico y LinkedIn (anadido v1.1.0, 2026-12-13).

Lee datos/*.csv, data/*.csv, datos/*.json (contactos) y contacto_*.json de este
repositorio. No requiere dependencias (solo biblioteca estandar).

Uso:
  python3 buscar_contactos.py --email texto        # busca en los correos
  python3 buscar_contactos.py --linkedin texto     # busca en LinkedIn (vacio = cualquiera con perfil)
  python3 buscar_contactos.py --con-email          # solo filas con correo
  python3 buscar_contactos.py --con-linkedin       # solo filas con LinkedIn
  python3 buscar_contactos.py --texto texto        # busqueda libre en toda la ficha
  python3 buscar_contactos.py --todos
"""
import argparse, csv, io, json, re, sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parent
SKIP_DIRS = {'.git','sos_out','__pycache__','build','dist','obj','bin','node_modules','output','.work'}

def norm(s):
    import unicodedata
    s = unicodedata.normalize('NFD', str(s or ''))
    s = ''.join(c for c in s if unicodedata.category(c) != 'Mn')
    return s.lower().strip()

def email_key(k): return k.lower() != 'email_verificacion' and ('email' in k.lower() or 'correo' in k.lower() or 'e-mail' in k.lower())

def cargar_fichas():
    fichas = []
    for ruta in sorted(RAIZ.rglob('*')):
        if any(p in SKIP_DIRS for p in ruta.parts): continue
        if ruta.suffix.lower() == '.csv':
            try: txt = ruta.read_text(encoding='utf-8', errors='replace')
            except Exception: continue
            lineas = [l for l in txt.splitlines() if l.strip()]
            if not lineas: continue
            delim = ';' if lineas[0].count(';') > lineas[0].count(',') else ','
            try: filas = list(csv.DictReader(io.StringIO(txt), delimiter=delim))
            except Exception: continue
            if not filas or not any(email_key(str(k)) for k in (filas[0].keys() if filas else [])): continue
            for f in filas: fichas.append((str(ruta.relative_to(RAIZ)), f))
        elif ruta.suffix.lower() == '.json' and ('contact' in ruta.name.lower() or 'datos' in ruta.name.lower() or 'coviran' in ruta.name.lower()):
            try: datos = json.load(open(ruta, encoding='utf-8'))
            except Exception: continue
            items = None
            if isinstance(datos, dict):
                for clave in ('contactos','contacts'):
                    if isinstance(datos.get(clave), list): items = datos[clave]; break
                if items is None and 'company' in datos and isinstance(datos.get('company'), dict):
                    comp = dict(datos['company']); comp.setdefault('nombre', comp.get('display_name','Coviran'))
                    soc = comp.get('social') or {}
                    if isinstance(soc, dict) and soc.get('linkedin'): comp['linkedin'] = soc['linkedin']
                    items = [comp] + list(datos.get('leadership') or [])
            elif isinstance(datos, list): items = datos
            if items:
                for f in items:
                    if isinstance(f, dict): fichas.append((str(ruta.relative_to(RAIZ)), f))
            elif isinstance(datos, dict) and any(email_key(str(k)) for k in datos.keys()):
                fichas.append((str(ruta.relative_to(RAIZ)), datos))
    return fichas

def main():
    ap = argparse.ArgumentParser(description='Busqueda por correo y LinkedIn')
    ap.add_argument('--email', default=None, help='texto a buscar en el correo')
    ap.add_argument('--linkedin', default=None, help='texto a buscar en LinkedIn (sin texto: cualquiera con perfil)')
    ap.add_argument('--texto', default=None, help='busqueda libre en toda la ficha')
    ap.add_argument('--con-email', action='store_true')
    ap.add_argument('--con-linkedin', action='store_true')
    ap.add_argument('--todos', action='store_true')
    a = ap.parse_args()
    fichas = cargar_fichas()
    def correos(f): return ' '.join(str(v) for k, v in f.items() if email_key(str(k)) and v)
    def linkedin_de(f):
        for k, v in f.items():
            if k.lower() == 'linkedin' and v: return str(v)
        soc = f.get('social')
        if isinstance(soc, dict) and soc.get('linkedin'): return str(soc['linkedin'])
        return ''
    res = []
    for origen, f in fichas:
        ok = True
        if a.email is not None and norm(a.email) not in norm(correos(f)): ok = False
        if a.con_email and not EMAIL_OK.search(correos(f)): ok = False
        if a.linkedin is not None:
            li = norm(linkedin_de(f))
            if a.linkedin == '':
                if not li: ok = False
            elif norm(a.linkedin) not in li: ok = False
        if a.con_linkedin and not linkedin_de(f): ok = False
        if a.texto is not None and norm(a.texto) not in norm(' '.join(str(v) for v in f.values())): ok = False
        if ok: res.append((origen, f))
    for origen, f in res:
        nombre = f.get('nombre') or f.get('name') or f.get('tienda') or f.get('id') or '?'
        print(f"[{origen}] {nombre}")
        c = correos(f).strip()
        if c: print(f"    Email: {c}")
        li = linkedin_de(f)
        if li: print(f"    LinkedIn: {li}")
        tel = f.get('telefono') or f.get('phone') or ''
        if tel: print(f"    Telefono: {tel}")
        ev = f.get('email_verificacion') or ''
        if ev: print(f"    Verificacion email: {ev}")
    print(f"\n{len(res)} resultado(s) de {len(fichas)} fichas.")
    return 0

import re as _re
EMAIL_OK = _re.compile(r'[\w\.\-\+]+@[\w\.\-]+\.[a-zA-Z]{2,}')
if __name__ == '__main__':
    sys.exit(main())
