#!/usr/bin/env python3
# Ex-YU EPG Cloud Merger - Spaja 6 Open-EPG izvora u jedan epg.xml.gz fajl.

import gzip
import io
import os
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timedelta, timezone

EPG_SOURCES = [
    "https://www.open-epg.com/files/croatia.xml.gz",
    "https://www.open-epg.com/files/serbia.xml.gz",
    "https://www.open-epg.com/files/bosnia.xml.gz",
    "https://www.open-epg.com/files/slovenia.xml.gz",
    "https://www.open-epg.com/files/montenegro.xml.gz",
    "https://www.open-epg.com/files/macedonia.xml.gz",
]

OUTPUT_GZ = "epg.xml.gz"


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


def open_source_stream(url: str):
    req = urllib.request.Request(
        url,
        headers={"User-Agent": "EPGCloud-GitHubActions/1.0 (+XMLTV)"},
    )
    with urllib.request.urlopen(req, timeout=90) as resp:
        data = resp.read()
    if data[:2] == b"\x1f\x8b":
        return gzip.GzipFile(fileobj=io.BytesIO(data))
    return io.BytesIO(data)


def main():
    cutoff = datetime.now(timezone.utc) - timedelta(hours=4)
    seen_channels = set()
    seen_programmes = set()
    channels_out = []
    programmes_out = []

    for url in EPG_SOURCES:
        print(f"Fetching {url} ...")
        try:
            with open_source_stream(url) as stream:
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
                        stop = (elem.attrib.get("stop") or "").strip()
                        stop_dt = parse_xmltv_time(stop)
                        if stop_dt and stop_dt < cutoff:
                            elem.clear()
                            continue
                        key = (cid, start)
                        if cid and start and key not in seen_programmes:
                            seen_programmes.add(key)
                            programmes_out.append(ET.tostring(elem, encoding="unicode"))
                        elem.clear()
        except Exception as exc:
            print(f"Warning: failed {url}: {exc}")

    if not channels_out:
        raise SystemExit("No EPG channels fetched; aborting update.")

    tmp_path = OUTPUT_GZ + ".tmp"
    with gzip.open(tmp_path, "wt", encoding="utf-8", compresslevel=9) as out:
        out.write('<?xml version="1.0" encoding="UTF-8"?>\n')
        out.write('<tv generator-info-name="EPG Cloud Ex-YU Merger">\n')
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
    print(f"Merged {len(channels_out)} channels and {len(programmes_out)} programmes into {OUTPUT_GZ}")


if __name__ == "__main__":
    main()
