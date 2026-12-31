"""Cetak titik tengah elemen UI pertama yang teksnya diawali argumen ke-1 (abaikan huruf besar)."""
import re
import sys
import xml.etree.ElementTree as ET

wanted, path = sys.argv[1].lower(), sys.argv[2]
try:
    nodes = list(ET.parse(path).iter("node"))
    exact = [n for n in nodes if n.get("text", "").lower() == wanted]
    for node in exact or nodes:
        if node.get("text", "").lower().startswith(wanted):
            a, b, c, d = map(int, re.findall(r"\d+", node.get("bounds")))
            print((a + c) // 2, (b + d) // 2)
            break
except (OSError, ET.ParseError):
    pass
