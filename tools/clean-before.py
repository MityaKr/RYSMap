"""Убрать из карты RYSMap чанки, снятые раньше заданного времени (ошибка 18.12: в карту нового мира
переехала карта удалённого мира с тем же именем; время скана у каждого чанка есть в регионе, docs/format.md).

    python clean-before.py <папка карты w-...> "2026-12-18 12:15" [--stale <папка>] [--dry-run]

Запускать только при закрытой игре. Каждый изменённый или убранный регион сначала копируется в --stale
(по умолчанию <папка игры>/_stale/rysmap-clean-<время>/<ключ мира>/...). Регион без новых чанков уходит туда
целиком, в остальных старые чанки становятся неразведанными (высота -32768, блок, биом и вода 0).
Слои этажей пещер чистятся так же. Файлы не удаляются.
"""
import argparse
import datetime
import os
import shutil
import struct
import sys
import zlib

N = 512 * 512


def parse(raw):
    if raw[:4] != b"RYSM":
        raise ValueError("no RYSM magic")
    if raw[4] != 1:
        raise ValueError("version %d" % raw[4])
    if struct.unpack(">I", raw[-4:])[0] != (zlib.crc32(raw[:-4]) & 0xFFFFFFFF):
        raise ValueError("bad CRC32")
    count = raw[5]
    rx, rz = struct.unpack(">ii", raw[6:14])
    pos, layers = 14, []
    for _ in range(count):
        floor = raw[pos]
        pos += 1
        present = list(struct.unpack(">16q", raw[pos:pos + 128]))
        pos += 128
        times = list(struct.unpack(">1024i", raw[pos:pos + 4096]))
        pos += 4096
        (length,) = struct.unpack(">i", raw[pos:pos + 4])
        pos += 4
        data = bytearray(zlib.decompress(raw[pos:pos + length]))
        pos += length
        if len(data) != N * 6:
            raise ValueError("data %d bytes" % len(data))
        layers.append([floor, present, times, data])
    if pos != len(raw) - 4:
        raise ValueError("trailing bytes")
    return rx, rz, layers


def encode(rx, rz, layers):
    out = bytearray(b"RYSM")
    out += bytes([1, len(layers)])
    out += struct.pack(">ii", rx, rz)
    for floor, present, times, data in layers:
        out += bytes([floor])
        out += struct.pack(">16q", *present)
        out += struct.pack(">1024i", *times)
        packed = zlib.compress(bytes(data), 5)
        out += struct.pack(">i", len(packed)) + packed
    out += struct.pack(">I", zlib.crc32(bytes(out)) & 0xFFFFFFFF)
    return bytes(out)


def clear_chunk(data, cx, cz):
    # высота i16 (2N), блок u16 (2N), биом u8 (N), вода и свет u8 (N); столбец z*512+x
    for z in range(cz * 16, cz * 16 + 16):
        i = z * 512 + cx * 16
        data[2 * i:2 * (i + 16)] = b"\x80\x00" * 16
        data[2 * N + 2 * i:2 * N + 2 * (i + 16)] = b"\x00\x00" * 16
        data[4 * N + i:4 * N + i + 16] = b"\x00" * 16
        data[5 * N + i:5 * N + i + 16] = b"\x00" * 16


def clean(raw, cutoff):
    """(новые байты или None, если чанков новее нет; убрано; осталось)."""
    rx, rz, layers = parse(raw)
    removed = kept = 0
    for layer in layers:
        present, times, data = layer[1], layer[2], layer[3]
        for idx in range(1024):
            if not (present[idx >> 6] >> (idx & 63)) & 1:
                continue
            if times[idx] >= cutoff:
                kept += 1
                continue
            removed += 1
            bits = present[idx >> 6] & ~(1 << (idx & 63))
            present[idx >> 6] = bits - (1 << 64) if bits >= (1 << 63) else bits
            times[idx] = 0
            clear_chunk(data, idx & 31, idx >> 5)
    if kept == 0:
        return None, removed, 0
    return encode(rx, rz, layers), removed, kept


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("folder")
    ap.add_argument("before", help='"ГГГГ-ММ-ДД ЧЧ:ММ" по местному времени')
    ap.add_argument("--stale")
    ap.add_argument("--dry-run", action="store_true")
    a = ap.parse_args()
    folder = os.path.abspath(a.folder)
    cutoff = int(datetime.datetime.strptime(a.before, "%Y-%m-%d %H:%M").timestamp())
    stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    stale = a.stale or os.path.join(os.path.dirname(os.path.dirname(folder)), "_stale", "rysmap-clean-" + stamp)
    stale = os.path.join(stale, os.path.basename(folder))
    total_removed = total_kept = files = dropped = 0
    for root, dirs, names in os.walk(folder):
        dirs[:] = [d for d in dirs if d != "_broken"]
        for name in sorted(names):
            if not (name.startswith("r.") and name.endswith(".rmap")):
                continue
            path = os.path.join(root, name)
            with open(path, "rb") as f:
                raw = f.read()
            new, removed, kept = clean(raw, cutoff)
            total_removed += removed
            total_kept += kept
            rel = os.path.relpath(path, folder)
            if removed == 0:
                continue
            files += 1
            print("%-40s убрано %4d, осталось %4d%s" % (rel, removed, kept, "  (весь файл в _stale)" if new is None else ""))
            if a.dry_run:
                continue
            backup = os.path.join(stale, rel)
            os.makedirs(os.path.dirname(backup), exist_ok=True)
            if new is None:
                shutil.move(path, backup)
                dropped += 1
            else:
                shutil.copy2(path, backup)
                parse(new)  # проверка перед записью
                tmp = path + ".tmp"
                with open(tmp, "wb") as f:
                    f.write(new)
                os.replace(tmp, path)
    print("чанков убрано %d, осталось %d; регионов изменено %d, из них целиком в _stale %d" % (total_removed, total_kept, files, dropped))
    if not a.dry_run and files:
        print("копии: " + stale)


if __name__ == "__main__":
    sys.exit(main())
