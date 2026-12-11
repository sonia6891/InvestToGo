#!/usr/bin/env python3
"""Writes SharedFixtures/face-to-face/vectors.json: the face-to-face battle protocol's shared test vectors
(design 5.4-5.5). Independent of the Swift code, standard library only; Android reuses the file.

Run from the repository root:  python Scripts/face_to_face_vectors.py
"""
import hashlib
import json
import os

PREFIX = "etftogo-f2f-v1|"


def card(code, order, series, level=1, alloc=None, lv10=None):
    """A DeckCard as Swift encodes it: keys code, order, series, level, alloc (all four keys), lv10 only when set."""
    a = alloc or {}
    out = {
        "code": code,
        "order": order,
        "series": series,
        "level": level,
        "alloc": {"atk": a.get("atk", 0), "def": a.get("def", 0), "hp": a.get("hp", 0), "spd": a.get("spd", 0)},
    }
    if lv10 is not None:
        out["lv10"] = lv10
    return out


def canonical(deck):
    parts = []
    for c in sorted(deck, key=lambda c: c["order"]):
        al = c["alloc"]
        parts.append(",".join([
            c["code"], str(c["order"]), c["series"], str(c["level"]),
            str(al["atk"]), str(al["def"]), str(al["hp"]), str(al["spd"]),
            c.get("lv10", "-"),
        ]))
    # Joined with ";", no trailing ";" (design 5.5).
    return ";".join(parts)


def sha(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def make_case(name, deck_a, deck_b, nonce_a, nonce_b):
    ca, cb = canonical(deck_a), canonical(deck_b)
    d = sha(PREFIX + "seed|" + nonce_a + "|" + nonce_b)
    return {
        "name": name,
        "deckA": deck_a,
        "deckB": deck_b,
        "nonceA": nonce_a,
        "nonceB": nonce_b,
        "canonicalA": ca,
        "canonicalB": cb,
        "commitA": sha(PREFIX + "commit|" + nonce_a + "|" + ca),
        "commitB": sha(PREFIX + "commit|" + nonce_b + "|" + cb),
        "digest": d,
        "seed": d[0:16],
        "battleID": "f2f-" + d[16:48],
    }


DEMO_A = [
    card("0050", 1, "marketCap"), card("00878", 2, "highDividend"), card("006208", 3, "marketCap"),
    card("00679B", 4, "bond"), card("00713", 5, "highDividend"),
]
DEMO_B = [
    card("0056", 1, "highDividend"), card("00919", 2, "highDividend"), card("00720B", 3, "bond"),
    card("00881", 4, "theme"), card("00692", 5, "marketCap"),
]

# Trained cards, deliberately out of order.
TRAINED_A = [
    card("00713", 5, "highDividend", 4, {"def": 3}),
    card("0050", 1, "marketCap", 10, {"atk": 4, "def": 2, "hp": 2, "spd": 1}, "boost"),
    card("00679B", 4, "bond", 10, {"hp": 9}, "move"),
    card("006208", 3, "marketCap", 2, {"spd": 1}),
    card("00878", 2, "highDividend", 7, {"atk": 2, "def": 2, "hp": 1, "spd": 1}),
]
TRAINED_B = [
    card("00692", 3, "marketCap", 10, {"atk": 9}, "boost"),
    card("0056", 1, "highDividend", 3, {"atk": 1, "hp": 1}),
    card("00881", 5, "theme", 1),
    card("00919", 2, "highDividend", 5, {"spd": 4}),
    card("00720B", 4, "bond", 6, {"def": 2, "hp": 3}),
]

NONCE_ZERO, NONCE_F = "0" * 64, "f" * 64
NONCE_A, NONCE_B = hashlib.sha256(b"a").hexdigest(), hashlib.sha256(b"b").hexdigest()
NONCE_B_ONE_OFF = NONCE_B[:-1] + ("0" if NONCE_B[-1] != "0" else "1")

CASES = [
    make_case("demo decks, nonces all 0 and all f", DEMO_A, DEMO_B, NONCE_ZERO, NONCE_F),
    make_case("trained decks given out of order", TRAINED_A, TRAINED_B, NONCE_A, NONCE_B),
    make_case("same decks, nonceB differs in its last character", TRAINED_A, TRAINED_B, NONCE_A, NONCE_B_ONE_OFF),
]

def wire(obj):
    """A message as it goes over the air: keys in the given order, no spaces, non-ASCII as raw UTF-8."""
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"))


def make_frame(name, message, size):
    """The message (UTF-8 JSON) behind a 4-byte big-endian length, cut into chunks of at most `size` bytes."""
    body = message.encode("utf-8")
    data = len(body).to_bytes(4, "big") + body
    chunks = [data[i:i + size].hex() for i in range(0, len(data), size)]
    return {"name": name, "message": message, "size": size, "chunks": chunks}


HELLO = wire({"t": "hello", "v": 1, "nick": "小存"})
FRAMES = [
    make_frame("hello cut at 20 bytes", HELLO, 20),
    make_frame("hello cut at 185 bytes", HELLO, 185),
]

OUT = {"version": 1, "cases": CASES, "frames": FRAMES}


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    path = os.path.join(root, "SharedFixtures", "face-to-face", "vectors.json")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(OUT, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("wrote", path)
    for c in CASES:
        print(c["name"])
        print("  canonicalA", c["canonicalA"])
        print("  commitA   ", c["commitA"])
        print("  digest    ", c["digest"], "seed", c["seed"], c["battleID"])


if __name__ == "__main__":
    main()
