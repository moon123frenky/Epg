#!/usr/bin/env python3
# EPG Cloud Merger - Fetches Open-EPG feeds for all countries in playlist_channels.json,
# matches channels with country-aware rules, injects exact playlist display-name aliases
# for automatic IPTV player matching, and outputs a compact epg.xml.gz.

import gzip
import io
import json
import os
import re
import tempfile
import time
import unicodedata
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timedelta, timezone

PLAYLIST_JSON = os.path.join(os.path.dirname(__file__), "playlist_channels.json")
OUTPUT_GZ = "epg.xml.gz"
USER_AGENT = "EPGCloud-GitHubActions/2.0 (+XMLTV)"

# Country feeds on open-epg.com/files/ (ordered by regional priority)
COUNTRY_SLUGS = [
    ("HR", "croatia"),
    ("RS", "serbia"),
    ("BA", "bosnia"),
    ("SI", "slovenia"),
    ("ME", "montenegro"),
    ("MK", "macedonia"),
    ("DE", "germany"),
    ("AT", "austria"),
    ("CH", "switzerland"),
    ("RO", "romania"),
    ("NL", "netherlands"),
    ("SK", "slovakia"),
    ("CZ", "czech"),
    ("PL", "poland"),
    ("HU", "hungary"),
    ("TR", "turkey"),
    ("AL", "albania"),
    ("IT", "italy"),
    ("SE", "sweden"),
    ("DK", "denmark"),
    ("FR", "france"),
    ("BE", "belgium"),
    ("RU", "russia"),
    ("GB", "unitedkingdom"),
    ("US", "unitedstates"),
    ("LU", "luxembourg"),
]

EXYU_COUNTRIES = ["RS", "HR", "BA", "SI", "ME", "MK"]

# Playlist-only synthetic / VOD-loop channels that have no real broadcast EPG
SKIP_NAME_PATTERNS = [
    re.compile(r"^m\s+\d+$", re.I),
    re.compile(r"^d\s+\d+$", re.I),
    re.compile(r"^test\s*\d*", re.I),
    re.compile(r"^(ir|ye|ma)\s+stream\b", re.I),
    re.compile(r"^max\s+(select|1|2|mix|hd\s+\d|action|comedy|oldies|adventure|plus|horror|scifi|serije|living|zabava|dokus|cinema|komedie|hits|krimi|cartoon)\b", re.I),
    re.compile(r"^mix\s+movie", re.I),
    re.compile(r"^mix\s+hits\s+movies", re.I),
    re.compile(r"^film\s+select\s+\d+", re.I),
    re.compile(r"^(exyu\s+serijski|exyu\s+film|top\s+yu\s+film|yuromax|baby\s+maxi|baby\s+max\s+eng)$", re.I),
]

NOISE_TOKENS = {
    "hevc", "fullhd", "fhd", "uhd", "4k", "hd", "sd", "hls", "vip", "raw",
    "backup", "h265", "h264", "50fps", "25fps", "720p", "1080p", "novi",
}

TRAILING_COUNTRY_TOKENS = {
    "hr", "cro", "sr", "srb", "rs", "ba", "bih", "bh", "si", "slo", "mk",
    "me", "cg", "mne", "de", "at", "ch", "ro", "nl", "pl", "pol", "sk", "cz",
    "hu", "h", "tr", "al", "alb", "it", "se", "swe", "dk", "fr", "fra",
    "be", "ru", "rus", "uk", "gb", "us", "usa", "lu", "int",
}

# Exact normalized-name -> extra canonical search aliases
ALIAS_MAP = {
    # Ex-YU
    "prvatv": ["prva", "prva tv", "prva srpska"],
    "nova s": ["nova s", "nova tv s"],
    "nova tv s": ["nova s"],
    "slo tv1": ["tv slo 1", "slo 1", "tv slovenija 1"],
    "slo tv2": ["tv slo 2", "slo 2", "tv slovenija 2"],
    "slo tv3": ["tv slo 3", "slo 3", "tv slovenija 3"],
    "rtv cg 1": ["rtcg 1", "tvcg 1", "rtcg1"],
    "rtv cg 2": ["rtcg 2", "tvcg 2", "rtcg2"],
    "pink 2 red": ["red tv", "pink 2"],
    "redtv": ["red tv"],
    "hbo adria": ["hbo", "hbo 1", "hbo adria"],
    "hbo 1": ["hbo", "hbo 1"],
    "cinemax 1": ["cinemax", "cinemax 1"],
    "star channel": ["star channel", "star", "fox"],
    "star life": ["star life", "fox life"],
    "star crime": ["star crime", "fox crime"],
    "star movies": ["star movies", "fox movies"],
    "discovery id": ["id", "investigation discovery", "discovery id"],
    "natgeo": ["national geographic"],
    "ngc": ["national geographic"],
    "natgeo wild": ["national geographic wild", "nat geo wild"],
    "nat geo wild": ["national geographic wild", "natgeo wild"],
    "national geo": ["national geographic"],
    "history channel": ["history", "history channel"],
    "nick junior": ["nick jr", "nickjr", "nick junior"],
    "scifi": ["sci fi", "syfy"],
    "arena sport 1x2": ["arena 1x2", "arena sport 1x2"],
    "arena fight": ["arena fight"],
    "arena esport": ["arena esport"],
    "arena tenis": ["arena tennis", "arena tenis"],
    "arena adrenalin": ["arena adrenalin"],
    "max sport 1": ["maxsport 1", "max sport 1"],
    "max sport 2": ["maxsport 2", "max sport 2"],
    "max sport 3": ["maxsport 3", "max sport 3"],
    "bht 1": ["bht1", "bht 1"],
    "federalna": ["ftv", "federalna tv"],
    "super star": ["superstar", "superstar tv"],
    "super star 2": ["superstar 2", "superstar 2 tv"],
    "super star 3": ["superstar 3", "superstar 3 tv"],
    "eurocinema 1": ["eurocinema 1", "euro cinema 1"],
    "eurocinema 2": ["eurocinema 2", "euro cinema 2"],
    "eurocinema 3": ["eurocinema 3", "euro cinema 3"],
    "eurocinema 4": ["eurocinema 4", "euro cinema 4"],
    "kitchen": ["kitchen tv", "24kitchen"],
    "24 kitchen": ["24kitchen", "24 kitchen"],
    "lov i ribolov": ["lov i ribolov", "the fishing and hunting"],
    "fishing and hunting": ["fishing and hunting", "the fishing and hunting", "lov i ribolov"],
    "pink media bh": ["pink bh"],
    "pink media": ["pink bh"],
    "pink media m": ["pink m"],
    "pink crime mistery": ["pink crime and mystery"],
    "pink sci fi fantasy": ["pink sci fi and fantasy"],
    "pink rock n roll": ["pink rock and roll"],
    "pink roll": ["pink rock and roll"],
    "pink vesti": ["vesti", "pink vesti"],
    "bn televizija 2": ["bn 2"],
    "tv k3 prnjavor": ["tv k3", "k3"],
    "kanal 6 travnik": ["kanal 6"],
    "alfa tv sa": ["alfa tv"],
    "rtv tk tuzla": ["rtv tk"],
    "tv tk slon": ["tv slon"],
    "herceg novi tv": ["rtv herceg novi", "herceg novi"],
    "herceg novi": ["rtv herceg novi"],
    "rtv niksic": ["tv niksic"],
    "rtv cg 3": ["rtcg 3", "rtcg sat"],
    "mne sport": ["mnesport 1"],
    "travel": ["travel channel"],
    "travel serbia": ["travel channel"],
    "viasat explorer": ["viasat explore"],
    "nova serije": ["nova series"],
    "n1 hrvatski": ["n1"],
    "otvorena": ["otvorena televizija"],
    "vinkovacka": ["plava vinkovacka"],
    "mrt3 sobranje": ["mrt sobraniski", "mrt 3"],
    "planet plus": ["planet 2"],
    "2 nova 24": ["nova 24 tv 2", "nova24 tv 2"],
    "pop brio": ["brio"],
    "pop kino": ["kino", "kino tv"],
    "pop oto": ["oto"],
    "cinemax slo 2": ["cinemax 2"],
    "veseljak": ["tv veseljak golica"],
    "una tv srbija": ["una tv", "una"],
    "una srbija": ["una tv", "una"],
    "euronews srbija": ["euronews serbia"],
    "newsmax balkan": ["newsmax balkans"],
    "belle amie nis": ["tv belle amie"],
    "sport klub esport": ["sk esports", "sport klub esports"],
    "folk toxic": ["toxic folk"],
    "toxic music": ["toxic tv"],
    "duga": ["tv duga plus"],
    "svet plus": ["kcn svet plus 3", "tv kcn svet plus 3", "tv svet"],
    "kanal lov": ["lov i ribolov", "the fishing and hunting"],
    # German / Austrian / Swiss (including Sky DE/AT & ORF 2 regional)
    "das erste": ["das erste", "ard"],
    "prosieben": ["prosieben", "pro 7", "pro7"],
    "pro 7": ["prosieben", "pro 7", "pro7"],
    "kabel eins": ["kabel eins", "kabel 1", "kabeleins"],
    "kabel 1": ["kabel eins", "kabel 1"],
    "kabel eins classic": ["kabel eins classics", "kabel 1 classics"],
    "curiosity": ["curiosity channel", "curiosity"],
    "universal channel": ["universal tv", "universal channel"],
    "deutsches musik fernsehen": ["dmf", "deutsches musikfernsehen"],
    "puls24 ostereich": ["puls 24", "puls24"],
    "r9 ostereich": ["r9", "r9 osterreich", "r9 austria"],
    "canal plus au": ["canal plus first", "canal plus"],
    "orf 2 wien": ["orf 2", "orf 2 w", "orf 2 wien"],
    "orf 2 burgenland": ["orf 2", "orf 2 b", "orf 2 burgenland"],
    "orf 2 oberosterreich": ["orf 2", "orf 2 o", "orf 2 oberosterreich"],
    "orf 2 no": ["orf 2", "orf 2 n", "orf 2 niederosterreich"],
    "orf 2 salzburg": ["orf 2", "orf 2 s", "orf 2 salzburg"],
    "orf 2 steiermark": ["orf 2", "orf 2 st", "orf 2 steiermark"],
    "orf 2 tirol": ["orf 2", "orf 2 t", "orf 2 tirol"],
    "sportdigital": ["sportdigital fussball", "sportdigital1", "sportdigital"],
    "rtl2": ["rtlzwei", "rtl zwei", "rtl 2", "rtl ii", "rtl ketto"],
    "rtl 2": ["rtlzwei", "rtl zwei", "rtl 2", "rtl ii", "rtl ketto"],
    "nitro": ["nitro", "rtl nitro"],
    "3 sat": ["3sat", "3 sat"],
    "home und garten": ["hgtv", "home and garden tv"],
    "street": ["13th street"],
    "warner serie": ["warner tv serie"],
    "warner comedy": ["warner tv comedy"],
    "warner tv film": ["warner tv film"],
    "atlantic": ["sky atlantic"],
    "cinema": ["sky cinema premieren", "sky cinema premiere"],
    "cinema thriller": ["sky cinema thriller"],
    "cinema classics": ["sky cinema classics"],
    "cinema family": ["sky cinema family"],
    "cinema hightlights": ["sky cinema highlights", "sky cinema special", "sky cinema best of"],
    "action": ["sky cinema action"],
    "documentaries": ["sky documentaries"],
    "nature": ["sky nature"],
    "kanal one": ["sky one"],
    "kanal krimi": ["sky krimi"],
    "sport b": ["sky sport bundesliga"],
    "sport top": ["sky sport top event"],
    "sport mix": ["sky sport mix"],
    "sport f1": ["sky sport f1"],
    "sport news": ["sky sport news"],
    "sport tennis": ["sky sport tennis"],
    "sport golf": ["sky sport golf"],
    "sport uk league": ["sky sport premier league"],
    "br fernsehen sud": ["br fernsehen sud", "br sud", "br fernsehen"],
    "br fernsehen nord": ["br fernsehen nord", "br nord", "br fernsehen"],
    "ndr fs sh": ["ndr schleswig holstein", "ndr fernsehen", "ndr"],
    "ndr niedersachsen": ["ndr niedersachsen", "ndr fernsehen", "ndr"],
    "mdr thuringen": ["mdr thuringen", "mdr fernsehen", "mdr"],
    "mdr sachsen": ["mdr sachsen", "mdr fernsehen", "mdr"],
    "rbb berlin": ["rbb berlin", "rbb fernsehen", "rbb"],
    "sr fernsehen": ["sr fernsehen", "sr"],
    "swr": ["swr fernsehen", "swr bw", "swr rp", "swr"],
    "wdr": ["wdr fernsehen", "wdr koln", "wdr"],
    "hr fernsehen": ["hr fernsehen", "hr"],
    "srf 2": ["srf zwei", "srf 2"],
    "rts un": ["rts 1", "rts un"],
    "suisse rts 1": ["rts 1", "rts un"],
    "rts deux": ["rts 2", "rts deux"],
    "orf sport plus": ["orf sport plus", "orf sport+"],
    # Netherlands
    "fox channel": ["star channel", "fox"],
    "bbc entertainment": ["bbc nl", "bbc first", "bbc entertainment"],
    "ziggo sport select": ["ziggo sport", "ziggo sport 1", "ziggo sport select"],
    "ziggo sport voetbal": ["ziggo sport 2", "ziggo sport voetbal"],
    "ziggo sport racing": ["ziggo sport 3", "ziggo sport racing"],
    "ziggo sport golf": ["ziggo sport 4", "ziggo sport golf"],
    "ziggo sport docu": ["ziggo sport 5", "ziggo sport docu"],
    "ziggo sport extra": ["ziggo sport 6", "ziggo sport extra"],
    # Italian
    "rai uno": ["rai 1", "rai uno"],
    "rai due": ["rai 2", "rai due"],
    "rai tre": ["rai 3", "rai tre"],
    "retequattro": ["rete 4", "retequattro"],
    "mediaset italia due": ["italia 2", "mediaset italia 2"],
    "20 mediaset": ["20", "20 mediaset", "canale 20"],
    # Hungarian
    "rtl klub": ["rtl", "rtl klub"],
    "rtlplus": ["rtl harom", "rtl plus", "rtl+"],
    "super 2": ["super tv2", "supertv2", "super tv 2"],
    "magyar atv": ["atv"],
    "cool": ["cool", "cool tv"],
    "dunaworld": ["duna world", "dunaworld"],
    "film plus": ["film+", "film plus"],
    "m plus": ["m4 sport+", "m plus"],
    # Polish
    "polsay news": ["polsat news"],
    # Romanian
    "antena star": ["antena stars", "antena star"],
    "pro x sport": ["pro arena", "pro x"],
    "acasa pro gold": ["acasa gold", "pro gold"],
    "looksport": ["prima sport 1", "look sport"],
    "digi 24 timisoara": ["digi 24", "digi24"],
    "romania tv int": ["romania tv"],
    "tvr timisoara": ["tvr timisoara", "tvr 1"],
    "tnt": ["warner tv", "tnt"],
    "b1": ["b1 tv", "b1"],
    # Slovak
    "stv1": ["jednotka", "stv 1", "rtvs 1"],
    "stv2": ["dvojka", "stv 2", "rtvs 2"],
    "rtvs 24": ["24", "rtvs 24", "stvr 24"],
    "joj plus 1": ["joj", "tv joj"],
    "joj cinema plus 1": ["joj cinema"],
    "joj wau": ["wau", "joj wau"],
    "tv nova": ["nova", "tv nova"],
    "sport": ["sport 1", "sport tv"],
    # Turkish
    "fox now": ["now", "fox"],
    "show": ["show tv"],
    "ntv turkiye": ["ntv"],
    "kanal 24": ["24", "24 tv", "kanal 24"],
    "trt 1": ["trt 1", "trt1"],
    "tv 8 5": ["tv8 5", "tv 8 5", "tv85"],
    # Albanian
    "tvsh": ["rtsh 1", "tvsh"],
    "tvsh 2": ["rtsh 2", "tvsh 2"],
    "tvsh news": ["rtsh 24", "rtsh news"],
    "alsatm": ["alsat m", "alsat"],
    # Russian
    "perviy kanal": ["pervyj kanal", "1 kanal", "perviy kanal", "channel one"],
    "pyatyy kanal": ["5 kanal", "pyatyj kanal", "pyatyy kanal"],
    "rossija 1": ["rossiya 1", "russia 1", "russia 1 hd"],
    "russia 24h": ["rossiya 24", "russia 24"],
    "tnt russie": ["tnt", "tnt russia"],
    # International / Belgium / France / Scandinavia
    "1 be": ["vrt 1", "een", "vrt een"],
    "2be belgien": ["vtm 2", "q2", "2be"],
    "be cine max": ["be cine", "be 1"],
    "blomberg news": ["bloomberg", "bloomberg tv", "bloomberg television"],
    "dw news": ["dw", "deutsche welle", "dw english"],
    "al jazeera": ["al jazeera english", "al jazeera"],
    "cartoon france": ["cartoon network"],
    "disney france": ["disney channel"],
    "canal plus": ["canal+", "canal plus"],
    "viasat football": ["v sport football", "viasat fotboll", "v sport fotboll"],
    "bein sport 1": ["bein sports 1", "bein sport 1"],
    "bein sport 2": ["bein sports 2", "bein sport 2"],
    "bein sport 3": ["bein sports 3", "bein sport 3"],
}


def strip_accents(text: str) -> str:
    text = (
        text.replace("đ", "d")
        .replace("Đ", "D")
        .replace("ł", "l")
        .replace("Ł", "L")
        .replace("ß", "ss")
        .replace("ı", "i")
        .replace("İ", "I")
    )
    nfd = unicodedata.normalize("NFD", text)
    return "".join(ch for ch in nfd if unicodedata.category(ch) != "Mn")


def normalize_base(raw: str, strip_trailing_country: bool = True) -> str:
    s = strip_accents(raw or "").lower().strip()
    # Strip Open-EPG trailing .cc country TLD (e.g. "24Kitchen.ba", "HRT 1.hr")
    s = re.sub(r"\.[a-z]{2}$", "", s)
    s = s.replace("&", " and ").replace("+", " plus ")
    # Separate attached HD/SD suffixes after digits (e.g. "24HD" -> "24 HD")
    s = re.sub(r"(\d)(hd|sd|fhd|uhd)\b", r"\1 \2", s)
    # Remove *hevc* style tags
    s = re.sub(r"\*[^*]+\*", " ", s)
    # Remove parenthesized country/quality tags like (ro), (pl), (ch), (hd)
    s = re.sub(r"\([^)]{1,12}\)", " ", s)
    # Keep alphanumerics and spaces
    s = re.sub(r"[^a-z0-9]+", " ", s).strip()
    tokens = [t for t in s.split() if t not in NOISE_TOKENS]
    if strip_trailing_country:
        while len(tokens) > 1 and tokens[-1] in TRAILING_COUNTRY_TOKENS:
            tokens.pop()
    return " ".join(tokens)


def normalize_no_tv(norm: str) -> str:
    tokens = [t for t in norm.split() if t != "tv"]
    return " ".join(tokens) if tokens else norm


def normalize_compact(norm: str) -> str:
    return norm.replace(" ", "")


def extract_numbers(norm: str):
    return re.findall(r"\d+", norm)


def is_skipped_playlist_channel(name: str, group: str) -> bool:
    if group.upper() == "SPORTSKI UZIVO (SPORT LIVE)":
        return True
    s = name.strip()
    for pat in SKIP_NAME_PATTERNS:
        if pat.search(s):
            return True
    return False


def infer_preferred_countries(group: str, name: str):
    g = group.upper()
    n_low = strip_accents(name).lower()
    n_tokens = set(re.findall(r"[a-z0-9]+", n_low))
    prefs = []

    # 1. Explicit country hints in channel name
    if "(hr)" in n_low or "(cro)" in n_low or re.search(r"\bhr\b", n_low):
        prefs.extend(["HR", "BA", "RS"])
    if "(rs)" in n_low or re.search(r"\b(sr|srb|serbia)\b", n_low):
        prefs.extend(["RS", "BA", "HR"])
    if re.search(r"\b(bih|bh|bosna)\b", n_low):
        prefs.extend(["BA", "RS", "HR"])
    if re.search(r"\bslo\b", n_low):
        prefs.extend(["SI", "HR"])
    if "(mk)" in n_low or re.search(r"\bmk\b", n_low):
        prefs.extend(["MK", "RS"])
    if re.search(r"\b(cg|mne)\b", n_low):
        prefs.extend(["ME", "RS", "BA"])
    if "(ch)" in n_low or "srf" in n_tokens or "suisse" in n_tokens or n_low.startswith("rsi "):
        prefs.extend(["CH", "DE", "AT", "FR", "IT"])
    if "orf" in n_tokens or "servus" in n_low or "puls 4" in n_low or re.match(r"^sport\s+a\s+\d+$", n_low):
        prefs.extend(["AT", "DE"])
    if "(de)" in n_low or re.search(r"\bde\b", n_low):
        prefs.extend(["DE", "AT", "CH"])
    if "(ro)" in n_low or re.search(r"\bro\b", n_low):
        prefs.extend(["RO"])
    if "(nl)" in n_low or re.search(r"\bnl\b", n_low):
        prefs.extend(["NL", "BE"])
    if "(pl)" in n_low or "(pol)" in n_low or re.search(r"\bpl\b", n_low):
        prefs.extend(["PL"])
    if re.search(r"\bsk\b", n_low) and "SLOVACKI" in g:
        prefs.extend(["SK", "CZ"])
    if re.search(r"\bhu\b", n_low):
        prefs.extend(["HU"])
    if re.search(r"\b(tr|turk|turkiye)\b", n_low):
        prefs.extend(["TR"])
    if re.search(r"\bdk\b", n_low):
        prefs.extend(["DK", "SE"])
    if "(swe)" in n_low or "svt" in n_tokens:
        prefs.extend(["SE", "DK"])
    if re.search(r"\b(fr|fra|france)\b", n_low):
        prefs.extend(["FR", "BE", "CH"])
    if re.search(r"\b(be|belgien)\b", n_low):
        prefs.extend(["BE", "FR", "NL"])
    if "(ru)" in n_low or re.search(r"\b(ru|rus|russie|russia)\b", n_low):
        prefs.extend(["RU"])
    if re.search(r"\busa\b", n_low):
        prefs.extend(["US", "GB"])
    if re.search(r"\balb\b", n_low):
        prefs.extend(["AL", "MK"])

    # 2. Group-level country preferences
    if "HRVATSKI" in g:
        prefs.extend(["HR", "BA", "RS", "SI"])
    elif "SRPSKI" in g or "PINK MEDIA" in g:
        prefs.extend(["RS", "BA", "HR", "ME"])
    elif "BOSANSKI" in g:
        prefs.extend(["BA", "RS", "HR", "ME"])
    elif "SLOVENSKI" in g:
        prefs.extend(["SI", "HR"])
    elif "MAKEDONSKI" in g:
        prefs.extend(["MK", "RS"])
    elif "CRNOGORSKI" in g:
        prefs.extend(["ME", "RS", "BA", "HR"])
    elif "DEUTSCHE" in g:
        prefs.extend(["DE", "AT", "CH"])
    elif "SVAJCAR" in g:
        prefs.extend(["CH", "DE", "AT", "FR", "IT"])
    elif "ROMANIA" in g:
        prefs.extend(["RO"])
    elif "HOLANDSKI" in g:
        prefs.extend(["NL", "BE", "GB"])
    elif "SLOVACKI" in g:
        prefs.extend(["SK", "CZ"])
    elif "POLJACI" in g:
        prefs.extend(["PL"])
    elif "MADJARSKI" in g:
        prefs.extend(["HU"])
    elif "TURKISH" in g:
        prefs.extend(["TR"])
    elif "ALBANIA" in g:
        prefs.extend(["AL", "MK"])
    elif "ITALY" in g:
        prefs.extend(["IT", "CH"])
    elif "SKANDINAVIA" in g:
        prefs.extend(["SE", "DK"])
    elif "RUSSIA" in g:
        prefs.extend(["RU"])
    elif "INTER." in g:
        prefs.extend(["FR", "BE", "CH", "GB", "US", "DE", "SE", "LU", "TR"])
    elif "SPORTSKI" in g:
        # Sky DE/AT disguised names inside SPORTSKI group
        if re.match(r"^sport\s+(b\s*\d*|a\s+\d+|\d+|top|mix|f1|news|tennis|golf|uk\s+league)$", n_low):
            prefs.extend(["DE", "AT"])
        elif "digi sport" in n_low or "looksport" in n_low:
            prefs.extend(["RO"])
        else:
            prefs.extend(["RS", "HR", "BA", "SI", "ME", "MK", "DE", "AT", "NL", "RO", "GB"])
    else:
        prefs.extend(EXYU_COUNTRIES)

    # Deduplicate preserving priority order
    out = []
    seen = set()
    for c in prefs:
        if c not in seen:
            seen.add(c)
            out.append(c)
    return out


def build_query_variants(group: str, name: str):
    g = group.upper()
    norm = normalize_base(name, strip_trailing_country=True)
    variants = []

    def add(v: str):
        v = v.strip()
        if v and v not in variants:
            variants.append(v)

    add(norm)

    # Dynamic pattern expansions
    # Arena 1 Premium -> Arena Premium 1 / Arena Sport Premium 1
    m = re.match(r"^arena\s+(\d+)\s+premium$", norm)
    if m:
        num = m.group(1)
        add(f"arena premium {num}")
        add(f"arena sport premium {num}")
        add(f"arena {num} premium")

    m = re.match(r"^arena\s+sport\s+premium\s+(\d+)$", norm)
    if m:
        num = m.group(1)
        add(f"arena premium {num}")
        add(f"arena {num} premium")

    # Sport klub N -> sportklub N, sk N
    m = re.match(r"^sport\s+klub\s+(\d+)$", norm)
    if m:
        num = m.group(1)
        add(f"sportklub {num}")
        add(f"sk {num}")
    elif norm.startswith("sport klub "):
        add(norm.replace("sport klub ", "sportklub ", 1))

    # Sky DE/AT disguised sport channels inside SPORTSKI
    if "SPORTSKI" in g:
        m = re.match(r"^sport\s+b\s+(\d+)$", norm)
        if m:
            add(f"sky sport bundesliga {m.group(1)}")
        m = re.match(r"^sport\s+a\s+(\d+)$", norm)
        if m:
            add(f"sky sport austria {m.group(1)}")
        m = re.match(r"^sport\s+(\d+)$", norm)
        if m and not re.search(r"\b(de|hu|sk)\b", name.lower()):
            add(f"sky sport {m.group(1)}")

    # Static alias map expansions
    if norm in ALIAS_MAP:
        for a in ALIAS_MAP[norm]:
            add(normalize_base(a, strip_trailing_country=False))

    no_tv = normalize_no_tv(norm)
    if no_tv in ALIAS_MAP:
        for a in ALIAS_MAP[no_tv]:
            add(normalize_base(a, strip_trailing_country=False))

    # Add no-tv variant last so exact match stays preferred
    if no_tv != norm:
        add(no_tv)

    # Country-specific contextual tweaks
    if "DEUTSCHE" in g and norm == "super rtl":
        add("super rtl")
        add("toggo plus")
    if "DEUTSCHE" in g and norm == "toggo":
        add("super rtl")
        add("toggo")

    return variants


def parse_xmltv_time(raw: str):
    if not raw or len(raw) < 12:
        return None
    try:
        base = raw[:14] if len(raw) >= 14 and raw[12:14].isdigit() else raw[:12] + "00"
        dt = datetime.strptime(base, "%Y%m%d%H%M%S").replace(tzinfo=timezone.utc)
        rest = raw[14:].strip()
        if len(rest) >= 5 and rest[0] in ("+", "-"):
            sign = 1 if rest[0] == "+" else -1
            oh = int(rest[1:3])
            om = int(rest[3:5])
            dt -= timedelta(minutes=sign * (oh * 60 + om))
        return dt
    except Exception:
        return None


def download_url(url: str):
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=90) as resp:
            return resp.read()
    except urllib.error.HTTPError as err:
        if err.code == 404:
            return None
        print(f"Warning: HTTP {err.code} for {url}")
        return None
    except Exception as exc:
        print(f"Warning: failed {url}: {exc}")
        return None


def discover_and_download_country_feeds(tmp_dir: str):
    feeds = []  # list of dicts: {idx, country, url, path}
    idx = 0
    for country, slug in COUNTRY_SLUGS:
        base_url = f"https://www.open-epg.com/files/{slug}.xml.gz"
        data = download_url(base_url)
        time.sleep(0.25)

        if data is not None:
            path = os.path.join(tmp_dir, f"feed_{idx}_{country}.xml.gz")
            with open(path, "wb") as f:
                f.write(data)
            feeds.append({"idx": idx, "country": country, "url": base_url, "path": path})
            idx += 1
            # Check additional numbered shards (slug2..slug6) if Open-EPG splits this country
            shard_start = 2
        else:
            # No unnumbered file -> check numbered shards starting at 1
            shard_start = 1

        for shard in range(shard_start, 7):
            shard_url = f"https://www.open-epg.com/files/{slug}{shard}.xml.gz"
            sdata = download_url(shard_url)
            time.sleep(0.25)
            if sdata is None:
                break
            path = os.path.join(tmp_dir, f"feed_{idx}_{country}_{shard}.xml.gz")
            with open(path, "wb") as f:
                f.write(sdata)
            feeds.append({"idx": idx, "country": country, "url": shard_url, "path": path})
            idx += 1

    print(f"Downloaded {len(feeds)} EPG feed files across {len({f['country'] for f in feeds})} countries.")
    return feeds


def open_feed_stream(path: str):
    with open(path, "rb") as f:
        magic = f.read(2)
    if magic == b"\x1f\x8b":
        return gzip.open(path, "rb")
    return open(path, "rb")


def index_all_channels(feeds):
    # Global candidate list & lookup tables
    # candidate = {feed_idx, country, cid, display_names, elem_xml, norms, compacts, no_tvs}
    candidates = []
    by_norm = {}
    by_compact = {}
    by_no_tv = {}
    seen_feed_cid = set()

    for feed in feeds:
        fidx = feed["idx"]
        country = feed["country"]
        count = 0
        try:
            with open_feed_stream(feed["path"]) as stream:
                for _, elem in ET.iterparse(stream, events=("end",)):
                    if elem.tag == "channel":
                        cid = (elem.attrib.get("id") or "").strip()
                        if cid and (fidx, cid) not in seen_feed_cid:
                            seen_feed_cid.add((fidx, cid))
                            names = [
                                (dn.text or "").strip()
                                for dn in elem.findall("display-name")
                                if (dn.text or "").strip()
                            ]
                            if not names:
                                names = [cid]
                            # Also index cid stem (e.g. "HRT1.hr" -> "HRT1")
                            cid_stem = cid.split(".")[0]
                            all_labels = list(names)
                            if cid_stem and cid_stem not in all_labels:
                                all_labels.append(cid_stem)

                            norms = set()
                            compacts = set()
                            no_tvs = set()
                            for lbl in all_labels:
                                n = normalize_base(lbl, strip_trailing_country=True)
                                if n:
                                    norms.add(n)
                                    compacts.add(normalize_compact(n))
                                    nt = normalize_no_tv(n)
                                    if nt:
                                        no_tvs.add(nt)
                                        compacts.add(normalize_compact(nt))
                                n_full = normalize_base(lbl, strip_trailing_country=False)
                                if n_full and n_full != n:
                                    norms.add(n_full)
                                    compacts.add(normalize_compact(n_full))

                            cidx = len(candidates)
                            candidates.append({
                                "feed_idx": fidx,
                                "country": country,
                                "cid": cid,
                                "display_names": names,
                                "elem_xml": ET.tostring(elem, encoding="unicode"),
                                "norms": norms,
                                "compacts": compacts,
                                "no_tvs": no_tvs,
                            })
                            for k in norms:
                                by_norm.setdefault(k, []).append(cidx)
                            for k in compacts:
                                by_compact.setdefault(k, []).append(cidx)
                            for k in no_tvs:
                                by_no_tv.setdefault(k, []).append(cidx)
                            count += 1
                        elem.clear()
                    elif elem.tag == "programme":
                        elem.clear()
        except Exception as exc:
            print(f"Warning: failed indexing {feed['url']}: {exc}")
        print(f"  Indexed {count:4d} channels from [{country}] {feed['url']}")

    return candidates, by_norm, by_compact, by_no_tv


def match_playlist(playlist, candidates, by_norm, by_compact, by_no_tv):
    # Map (feed_idx, cid) -> ordered list of playlist display names to inject
    selected = {}
    matched_count = 0
    skipped_count = 0
    unmatched = []

    for item in playlist:
        group = item.get("group", "")
        name = item.get("name", "").strip()
        raw_name = item.get("raw_name", "")
        if not name:
            continue
        if is_skipped_playlist_channel(name, group):
            skipped_count += 1
            continue

        pref_countries = infer_preferred_countries(group, name)
        country_rank = {c: i for i, c in enumerate(pref_countries)}
        variants = build_query_variants(group, name)

        best_score = -1
        best_cidx = None

        for v_idx, variant in enumerate(variants):
            if not variant:
                continue
            v_nums = extract_numbers(variant)
            v_compact = normalize_compact(variant)
            v_no_tv = normalize_no_tv(variant)

            # Gather candidate indices from exact norm, compact, and no-tv tables
            scored_pool = {}
            for cidx in by_norm.get(variant, ()):
                scored_pool[cidx] = max(scored_pool.get(cidx, 0), 100)
            for cidx in by_compact.get(v_compact, ()):
                scored_pool[cidx] = max(scored_pool.get(cidx, 0), 92)
            for cidx in by_no_tv.get(v_no_tv, ()):
                scored_pool[cidx] = max(scored_pool.get(cidx, 0), 86)

            for cidx, base_pts in scored_pool.items():
                cand = candidates[cidx]
                # Enforce number safety: numbers in candidate's best label must align
                num_ok = False
                for cn in cand["norms"]:
                    if extract_numbers(cn) == v_nums:
                        num_ok = True
                        break
                if not num_ok:
                    continue

                # Country affinity bonus (strong preference for the right country feed!)
                rank = country_rank.get(cand["country"])
                if rank is not None:
                    country_bonus = 60 - min(rank * 8, 45)
                else:
                    # Only allow cross-country fallback for longer, unambiguous channel names
                    if len(v_compact) < 4:
                        continue
                    country_bonus = 0

                # Slight penalty for later fallback query variants
                variant_penalty = min(v_idx * 2, 12)
                total = base_pts + country_bonus - variant_penalty
                if total > best_score:
                    best_score = total
                    best_cidx = cidx

            # Early exit on strong preferred-country exact match
            if best_score >= 150:
                break

        if best_cidx is not None:
            cand = candidates[best_cidx]
            key = (cand["feed_idx"], cand["cid"])
            aliases = selected.setdefault(key, {"cand": cand, "aliases": []})["aliases"]
            if name not in aliases:
                aliases.append(name)
            if raw_name and raw_name not in aliases:
                aliases.append(raw_name)
            matched_count += 1
        else:
            unmatched.append((group, name))

    return selected, matched_count, skipped_count, unmatched


def inject_aliases_into_channel_xml(elem_xml: str, aliases: list) -> str:
    elem = ET.fromstring(elem_xml)
    existing = {
        (dn.text or "").strip()
        for dn in elem.findall("display-name")
        if (dn.text or "").strip()
    }
    for alias in aliases:
        if alias not in existing:
            dn = ET.SubElement(elem, "display-name")
            dn.text = alias
            existing.add(alias)
    return ET.tostring(elem, encoding="unicode")


def fallback_merge_exyu():
    exyu_urls = [
        "https://www.open-epg.com/files/croatia.xml.gz",
        "https://www.open-epg.com/files/serbia.xml.gz",
        "https://www.open-epg.com/files/bosnia.xml.gz",
        "https://www.open-epg.com/files/slovenia.xml.gz",
        "https://www.open-epg.com/files/montenegro.xml.gz",
        "https://www.open-epg.com/files/macedonia.xml.gz",
    ]
    cutoff = datetime.now(timezone.utc) - timedelta(hours=4)
    seen_channels = set()
    seen_programmes = set()
    channels_out = []
    programmes_out = []
    for url in exyu_urls:
        data = download_url(url)
        if not data:
            continue
        stream = gzip.GzipFile(fileobj=io.BytesIO(data)) if data[:2] == b"\x1f\x8b" else io.BytesIO(data)
        with stream:
            for _, elem in ET.iterparse(stream, events=("end",)):
                if elem.tag == "channel":
                    cid = (elem.attrib.get("id") or "").strip()
                    if cid and cid not in seen_channels:
                        seen_channels.add(cid)
                        channels_out.append(ET.tostring(elem, encoding="unicode"))
                    elem.clear()
                elif elem.tag == "programme":
                    cid = (elem.attrib.get("channel") or "").strip()
                    start = (elem.attrib.get("start") or "").strip()
                    stop_dt = parse_xmltv_time((elem.attrib.get("stop") or "").strip())
                    if stop_dt and stop_dt < cutoff:
                        elem.clear()
                        continue
                    key = (cid, start)
                    if cid and start and key not in seen_programmes:
                        seen_programmes.add(key)
                        programmes_out.append(ET.tostring(elem, encoding="unicode"))
                    elem.clear()
    write_epg_gz(channels_out, programmes_out)


def write_epg_gz(channels_out, programmes_out):
    tmp_path = OUTPUT_GZ + ".tmp"
    with gzip.open(tmp_path, "wt", encoding="utf-8", compresslevel=9) as out:
        out.write('<?xml version="1.0" encoding="UTF-8"?>\n')
        out.write('<tv generator-info-name="EPG Cloud Playlist Merger">\n')
        for ch in channels_out:
            out.write(ch)
            if not ch.endswith("\n"):
                out.write("\n")
        for pr in programmes_out:
            out.write(pr)
            if not pr.endswith("\n"):
                out.write("\n")
        out.write("</tv>\n")
    os.replace(tmp_path, OUTPUT_GZ)
    size_mb = os.path.getsize(OUTPUT_GZ) / (1024 * 1024)
    print(f"Wrote {OUTPUT_GZ}: {len(channels_out)} channels, {len(programmes_out)} programmes ({size_mb:.2f} MB)")


# Include ALL channels from these 24 European countries (just like the original 6 Balkan feeds).
# US (43 MB) and RU (13 MB) are filtered to matched playlist channels so epg.xml.gz stays compact
# and well below GitHub's 50/100 MB limit and IPTV player memory limits.
FULL_INCLUDE_COUNTRIES = {
    "HR", "RS", "BA", "SI", "ME", "MK",
    "DE", "AT", "CH", "RO", "NL", "SK", "CZ",
    "PL", "HU", "TR", "AL", "IT", "SE", "DK",
    "FR", "BE", "GB", "LU",
}


def main():
    playlist = []
    if os.path.exists(PLAYLIST_JSON):
        with open(PLAYLIST_JSON, "r", encoding="utf-8") as f:
            playlist = json.load(f)
        print(f"Loaded {len(playlist)} playlist channels from {PLAYLIST_JSON}")
    else:
        print(f"{PLAYLIST_JSON} not found; merging all channels from European countries.")

    now_utc = datetime.now(timezone.utc)
    cutoff_past = now_utc - timedelta(hours=4)
    cutoff_future = now_utc + timedelta(days=4)

    with tempfile.TemporaryDirectory(prefix="epg_cloud_") as tmp_dir:
        feeds = discover_and_download_country_feeds(tmp_dir)
        if not feeds:
            raise SystemExit("No EPG feeds downloaded; aborting update.")

        candidates, by_norm, by_compact, by_no_tv = index_all_channels(feeds)
        selected = {}
        if playlist:
            selected, matched_count, skipped_count, unmatched = match_playlist(
                playlist, candidates, by_norm, by_compact, by_no_tv
            )
            print(
                f"Playlist matching: {matched_count} matched, {skipped_count} custom/VOD skipped, "
                f"{len(unmatched)} unmatched -> {len(selected)} playlist-matched EPG channels."
            )

        # Include ALL channels from FULL_INCLUDE_COUNTRIES plus all playlist-matched channels
        # (from any country including US/RU), injecting exact playlist aliases onto matched ones.
        per_feed_cid_map = {}  # feed_idx -> {orig_cid: final_cid}
        used_final_cids = set()
        channels_out = []

        for cand in candidates:
            key = (cand["feed_idx"], cand["cid"])
            matched_entry = selected.get(key)
            if cand["country"] not in FULL_INCLUDE_COUNTRIES and matched_entry is None:
                continue

            orig_cid = cand["cid"]
            final_cid = orig_cid
            if final_cid in used_final_cids:
                final_cid = f"{orig_cid}.{cand['country'].lower()}"
                suffix = 2
                while final_cid in used_final_cids:
                    final_cid = f"{orig_cid}.{cand['country'].lower()}{suffix}"
                    suffix += 1
            used_final_cids.add(final_cid)
            per_feed_cid_map.setdefault(cand["feed_idx"], {})[orig_cid] = final_cid

            if matched_entry is not None:
                elem = ET.fromstring(cand["elem_xml"])
                elem.set("id", final_cid)
                existing = {
                    (dn.text or "").strip()
                    for dn in elem.findall("display-name")
                    if (dn.text or "").strip()
                }
                for alias in matched_entry["aliases"]:
                    if alias not in existing:
                        dn = ET.SubElement(elem, "display-name")
                        dn.text = alias
                        existing.add(alias)
                channels_out.append(ET.tostring(elem, encoding="unicode"))
            elif final_cid != orig_cid:
                elem = ET.fromstring(cand["elem_xml"])
                elem.set("id", final_cid)
                channels_out.append(ET.tostring(elem, encoding="unicode"))
            else:
                channels_out.append(cand["elem_xml"])

        if not channels_out:
            raise SystemExit("Zero channels selected; aborting update.")

        # Stream channels and programmes directly to epg.xml.gz to keep RAM low
        feed_by_idx = {f["idx"]: f for f in feeds}
        tmp_path = OUTPUT_GZ + ".tmp"
        programme_count = 0

        with gzip.open(tmp_path, "wt", encoding="utf-8", compresslevel=9) as out:
            out.write('<?xml version="1.0" encoding="UTF-8"?>\n')
            out.write('<tv generator-info-name="EPG Cloud Full Europe + Playlist Merger">\n')
            for ch in channels_out:
                out.write(ch)
                if not ch.endswith("\n"):
                    out.write("\n")

            for fidx, cid_map in per_feed_cid_map.items():
                feed = feed_by_idx[fidx]
                seen_in_feed = set()
                try:
                    with open_feed_stream(feed["path"]) as stream:
                        for _, elem in ET.iterparse(stream, events=("end",)):
                            if elem.tag == "programme":
                                orig_cid = (elem.attrib.get("channel") or "").strip()
                                final_cid = cid_map.get(orig_cid)
                                if final_cid is not None:
                                    start = (elem.attrib.get("start") or "").strip()
                                    start_dt = parse_xmltv_time(start)
                                    stop_dt = parse_xmltv_time((elem.attrib.get("stop") or "").strip())
                                    if (stop_dt is None or stop_dt >= cutoff_past) and (
                                        start_dt is None or start_dt <= cutoff_future
                                    ):
                                        pkey = (final_cid, start)
                                        if start and pkey not in seen_in_feed:
                                            seen_in_feed.add(pkey)
                                            if final_cid != orig_cid:
                                                elem.set("channel", final_cid)
                                            pr_xml = ET.tostring(elem, encoding="unicode")
                                            out.write(pr_xml)
                                            if not pr_xml.endswith("\n"):
                                                out.write("\n")
                                            programme_count += 1
                                elem.clear()
                            elif elem.tag == "channel":
                                elem.clear()
                except Exception as exc:
                    print(f"Warning: failed extracting programmes from {feed['url']}: {exc}")

            out.write("</tv>\n")

        os.replace(tmp_path, OUTPUT_GZ)
        size_mb = os.path.getsize(OUTPUT_GZ) / (1024 * 1024)
        print(
            f"Wrote {OUTPUT_GZ}: {len(channels_out)} total channels, "
            f"{programme_count} programmes ({size_mb:.2f} MB)"
        )


if __name__ == "__main__":
    main()
