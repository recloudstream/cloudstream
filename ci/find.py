"""Cetak titik tengah elemen UI pertama yang teks / content-desc-nya diawali argumen ke-1.
Argumen berawalan "=" hanya menerima yang persis sama."""
import re
import sys
import xml.etree.ElementTree as ET

wanted, path = sys.argv[1].lower(), sys.argv[2]
strict = wanted.startswith("=")
wanted = wanted.lstrip("=")
try:
    nodes = list(ET.parse(path).iter("node"))
    labels = [(n, (n.get("text") or n.get("content-desc") or "").lower()) for n in nodes]
    exact = [n for n, label in labels if label == wanted]
    for node in exact if strict else exact or [n for n, label in labels if label.startswith(wanted)]:
        a, b, c, d = map(int, re.findall(r"\d+", node.get("bounds")))
        print((a + c) // 2, (b + d) // 2)
        break
except (OSError, ET.ParseError):
    pass
