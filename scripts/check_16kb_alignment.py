#!/usr/bin/env python3
"""Semak keserasian 16 KB memory page size bagi fail APK Android (ZIP + ELF PT_LOAD).

Penggunaan di Termux / Linux:
    python3 scripts/check_16kb_alignment.py laluan/ke/Document-Reader-arm64-v8a.apk
"""

import struct
import sys
import zipfile

PAGE_16KB = 16384
PT_LOAD = 1


def zip_data_offset(zf_file, info: zipfile.ZipInfo) -> int:
    """Kira offset sebenar permulaan bait data fail dalam arkib ZIP."""
    zf_file.seek(info.header_offset)
    header = zf_file.read(30)
    if len(header) < 30:
        raise ValueError(f"Header ZIP rosak untuk {info.filename}")
    sig, _, _, _, _, _, _, _, _, fname_len, extra_len = struct.unpack("<IHHHHHIIIHH", header)
    if sig != 0x04034B50:
        raise ValueError(f"Tandatangan local file header tidak sah untuk {info.filename}")
    return info.header_offset + 30 + fname_len + extra_len


def elf_min_load_align(data: bytes):
    """Pulangkan (elf_class_bits, min_p_align_bagi_PT_LOAD) atau None jika bukan ELF."""
    if len(data) < 52 or data[:4] != b"\x7fELF":
        return None
    ei_class = data[4]  # 1 = 32-bit, 2 = 64-bit
    ei_data = data[5]   # 1 = little endian, 2 = big endian
    endian = "<" if ei_data == 1 else ">"

    aligns = []
    if ei_class == 2:  # ELF64
        if len(data) < 64:
            return (64, [])
        e_phoff = struct.unpack_from(f"{endian}Q", data, 32)[0]
        e_phentsize, e_phnum = struct.unpack_from(f"{endian}HH", data, 54)
        for i in range(e_phnum):
            off = e_phoff + i * e_phentsize
            if off + 56 > len(data):
                break
            p_type = struct.unpack_from(f"{endian}I", data, off)[0]
            if p_type == PT_LOAD:
                p_align = struct.unpack_from(f"{endian}Q", data, off + 48)[0]
                aligns.append(p_align)
        return (64, aligns)
    elif ei_class == 1:  # ELF32
        e_phoff = struct.unpack_from(f"{endian}I", data, 28)[0]
        e_phentsize, e_phnum = struct.unpack_from(f"{endian}HH", data, 42)
        for i in range(e_phnum):
            off = e_phoff + i * e_phentsize
            if off + 32 > len(data):
                break
            p_type = struct.unpack_from(f"{endian}I", data, off)[0]
            if p_type == PT_LOAD:
                p_align = struct.unpack_from(f"{endian}I", data, off + 28)[0]
                aligns.append(p_align)
        return (32, aligns)
    return None


def inspect_apk(apk_path: str) -> int:
    print(f"=== Semakan 16 KB: {apk_path} ===")
    failed_64 = 0
    checked_so = 0

    with open(apk_path, "rb") as raw_f, zipfile.ZipFile(raw_f, "r") as zf:
        so_entries = [i for i in zf.infolist() if i.filename.startswith("lib/") and i.filename.endswith(".so")]
        if not so_entries:
            print("Tiada pustaka natif (.so) ditemui dalam APK ini.")
            return 0

        for info in sorted(so_entries, key=lambda x: x.filename):
            checked_so += 1
            parts = info.filename.split("/")
            abi = parts[1] if len(parts) > 2 else "unknown"
            is_64bit_abi = abi in ("arm64-v8a", "x86_64")

            uncompressed = info.compress_type == zipfile.ZIP_STORED
            offset = zip_data_offset(raw_f, info)
            zip_aligned_16k = uncompressed and (offset % PAGE_16KB == 0)

            elf_info = elf_min_load_align(zf.read(info.filename))
            if elf_info is None:
                elf_label = "BUKAN_ELF"
                elf_ok = False
            else:
                bits, aligns = elf_info
                min_align = min(aligns) if aligns else 0
                elf_ok = min_align >= PAGE_16KB
                elf_label = f"ELF{bits} PT_LOAD min_align=0x{min_align:x} ({min_align} B)"

            zip_label = (
                f"STORED offset=0x{offset:x} ({'16KB_OK' if zip_aligned_16k else 'NOT_16KB'})"
                if uncompressed
                else "COMPRESSED"
            )

            if is_64bit_abi:
                status = "LULUS" if (zip_aligned_16k and elf_ok) else "PERLU SEMAK"
                if status != "LULUS":
                    failed_64 += 1
            else:
                status = "INFO-32BIT"

            print(f"[{status:11s}] {info.filename} | {zip_label} | {elf_label}")

    print(f"Ringkasan: {checked_so} fail .so disemak | Isu 64-bit: {failed_64}")
    if failed_64 > 0:
        print("Nota: Jika pustaka pihak ketiga (cth. ML Kit) gagal p_align 16 KB, semak versi AAR terkini daripada penyedia.")
    return 1 if failed_64 > 0 else 0


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print("Penggunaan: python3 scripts/check_16kb_alignment.py <fail1.apk> [fail2.apk ...]")
        sys.exit(2)
    exit_code = 0
    for path in sys.argv[1:]:
        rc = inspect_apk(path)
        if rc != 0:
            exit_code = rc
    sys.exit(exit_code)
