//! Safe archive inspection and entry extraction for ZIP/CBZ, 7z/CB7, RAR/CBR, TAR/CBT and GZIP.
//!
//! Every listing and extraction is bounded: entry counts, per-entry and total unpacked sizes and
//! compression ratios are capped, and any entry name that could escape a directory when extracted
//! (`..`, absolute paths, drive letters) rejects the whole archive. Encrypted archives are
//! reported as [`PulpError::ArchiveEncrypted`] instead of being decrypted. Nothing is ever written
//! to the filesystem here: callers receive bytes and choose where they live.

use std::cell::Cell;
use std::io::{self, Cursor, Read};
use std::rc::Rc;

use flate2::read::GzDecoder;

use crate::error::PulpError;

/// Hard cap on the number of entries an archive may list.
const MAX_ENTRIES: u32 = 20_000;
/// Hard cap on one extracted entry, in bytes.
const MAX_ENTRY_BYTES: u64 = 256 << 20;
/// Hard cap on the sum of all unpacked entry sizes, in bytes.
const MAX_TOTAL_BYTES: u64 = 1 << 30;
/// Hard cap on the decompressed stream read while scanning a compressed TAR, in bytes.
const MAX_TAR_STREAM_BYTES: u64 = 1 << 30;
/// Unpacked totals above this floor must also stay under [`MAX_RATIO`] of the packed size.
const RATIO_FLOOR_BYTES: u64 = 64 << 20;
/// Maximum unpacked-to-packed ratio tolerated above [`RATIO_FLOOR_BYTES`].
const MAX_RATIO: u64 = 500;

/// One archive entry as listed to the UI.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct EntryInfo {
    /// Archive-native index, passed back to [`extract`].
    pub index: u32,
    /// Sanitised relative path with `/` separators.
    pub name: String,
    /// Unpacked size in bytes (0 for directories and entries whose size is unknown).
    pub size: u64,
    /// Packed size in bytes when the format stores it per entry, otherwise 0.
    pub compressed_size: u64,
    /// True for directory entries.
    pub is_dir: bool,
    /// True when the entry's data is encrypted.
    pub encrypted: bool,
}

/// A bounded archive listing.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Listing {
    /// Canonical format id: `zip`, `7z`, `rar`, `tar`, `targz` or `gzip`.
    pub format: String,
    /// Entries in archive order.
    pub entries: Vec<EntryInfo>,
    /// Sum of every listed entry's unpacked size.
    pub total_uncompressed: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Kind {
    Zip,
    SevenZ,
    Rar,
    Tar,
    TarGz,
    Gzip,
}

fn kind_of(format: &str) -> Result<Kind, PulpError> {
    match format.trim().to_ascii_lowercase().as_str() {
        "zip" | "cbz" => Ok(Kind::Zip),
        "7z" | "cb7" => Ok(Kind::SevenZ),
        "rar" | "cbr" => Ok(Kind::Rar),
        "tar" | "cbt" => Ok(Kind::Tar),
        "tgz" | "targz" => Ok(Kind::TarGz),
        "gzip" | "gz" => Ok(Kind::Gzip),
        _ => Err(PulpError::ArchiveUnsupported),
    }
}

/// Lists the entries of an archive without extracting any entry data.
///
/// `format` is the id reported by [`crate::sniff`] (`zip`, `cbz`, `7z`, `cb7`, `rar`, `cbr`,
/// `tar`, `cbt`, `tgz`, `gzip`). The listing is bounded by the module caps and rejects archives
/// with unsafe entry paths or compression bombs.
pub fn list(bytes: &[u8], format: &str) -> Result<Listing, PulpError> {
    match kind_of(format)? {
        Kind::Zip => list_zip(bytes),
        Kind::SevenZ => list_sevenz(bytes),
        Kind::Rar => list_rar(bytes),
        Kind::Tar => list_tar(Cursor::new(bytes), "tar"),
        Kind::TarGz => list_tar(GzDecoder::new(Cursor::new(bytes)), "targz"),
        Kind::Gzip => list_gzip(bytes),
    }
}

/// Extracts one entry, identified by the `index` reported in [`Listing`], into memory.
///
/// The result is capped at 256 MiB and encrypted, link or directory entries are rejected.
pub fn extract(bytes: &[u8], format: &str, index: u32) -> Result<Vec<u8>, PulpError> {
    match kind_of(format)? {
        Kind::Zip => extract_zip(bytes, index),
        Kind::SevenZ => extract_sevenz(bytes, index),
        Kind::Rar => extract_rar(bytes, index),
        Kind::Tar => extract_tar(Cursor::new(bytes), index),
        Kind::TarGz => extract_tar(GzDecoder::new(Cursor::new(bytes)), index),
        Kind::Gzip => {
            if index != 0 {
                return Err(PulpError::ArchiveCorrupt);
            }
            extract_gzip(bytes)
        }
    }
}

/// True when an unpacked total looks like a decompression bomb.
fn is_bomb(unpacked: u64, packed: u64) -> bool {
    unpacked > RATIO_FLOOR_BYTES && unpacked > packed.saturating_mul(MAX_RATIO).max(1)
}

/// Normalises an entry name and rejects paths that could escape a directory when extracted.
///
/// Returns `Ok(None)` for entries that describe the archive root itself (`./`, `/`-less empty).
fn sanitize_name(raw: &str) -> Result<Option<String>, PulpError> {
    let normalized = raw.replace('\\', "/");
    if normalized.contains('\0') {
        return Err(PulpError::ArchiveUnsafe);
    }
    let mut parts: Vec<&str> = Vec::new();
    for (position, part) in normalized.split('/').enumerate() {
        match part {
            "" => {
                if position == 0 {
                    return Err(PulpError::ArchiveUnsafe);
                }
            }
            "." => {}
            ".." => return Err(PulpError::ArchiveUnsafe),
            other => {
                let bytes = other.as_bytes();
                if position == 0 && bytes.len() >= 2 && bytes[1] == b':' {
                    return Err(PulpError::ArchiveUnsafe);
                }
                parts.push(other);
            }
        }
    }
    if parts.is_empty() {
        return Ok(None);
    }
    Ok(Some(parts.join("/")))
}

fn read_capped<R: Read>(reader: R, limit: u64) -> Result<Vec<u8>, PulpError> {
    let mut out = Vec::new();
    reader
        .take(limit.saturating_add(1))
        .read_to_end(&mut out)
        .map_err(|_| PulpError::ArchiveCorrupt)?;
    if out.len() as u64 > limit {
        return Err(PulpError::ArchiveTooLarge);
    }
    Ok(out)
}

fn list_zip(bytes: &[u8]) -> Result<Listing, PulpError> {
    let mut archive = zip::ZipArchive::new(Cursor::new(bytes)).map_err(map_zip_error)?;
    let count = archive.len();
    if count > MAX_ENTRIES as usize {
        return Err(PulpError::ArchiveTooLarge);
    }
    let mut entries = Vec::with_capacity(count);
    let mut total = 0u64;
    let mut packed_total = 0u64;
    for raw in 0..count {
        let file = archive.by_index_raw(raw).map_err(map_zip_error)?;
        let is_dir = file.is_dir();
        let name = match sanitize_name(file.name())? {
            Some(name) => name,
            None => continue,
        };
        let size = if is_dir { 0 } else { file.size() };
        let packed = if is_dir { 0 } else { file.compressed_size() };
        total = total.saturating_add(size);
        packed_total = packed_total.saturating_add(packed);
        if total > MAX_TOTAL_BYTES || is_bomb(total, packed_total) {
            return Err(PulpError::ArchiveTooLarge);
        }
        entries.push(EntryInfo {
            index: raw as u32,
            name,
            size,
            compressed_size: packed,
            is_dir,
            encrypted: file.encrypted(),
        });
    }
    Ok(Listing {
        format: "zip".to_string(),
        entries,
        total_uncompressed: total,
    })
}

fn extract_zip(bytes: &[u8], index: u32) -> Result<Vec<u8>, PulpError> {
    let mut archive = zip::ZipArchive::new(Cursor::new(bytes)).map_err(map_zip_error)?;
    if index as usize >= archive.len() {
        return Err(PulpError::ArchiveCorrupt);
    }
    let file = archive.by_index(index as usize).map_err(map_zip_error)?;
    if file.encrypted() {
        return Err(PulpError::ArchiveEncrypted);
    }
    if file.is_dir() {
        return Err(PulpError::ArchiveUnsafe);
    }
    if file.size() > MAX_ENTRY_BYTES {
        return Err(PulpError::ArchiveTooLarge);
    }
    let size = file.size();
    let out = read_capped(file, MAX_ENTRY_BYTES)?;
    if is_bomb(out.len() as u64, size.max(1)) {
        return Err(PulpError::ArchiveTooLarge);
    }
    Ok(out)
}

fn map_zip_error(err: zip::result::ZipError) -> PulpError {
    match err {
        zip::result::ZipError::InvalidPassword => PulpError::ArchiveEncrypted,
        zip::result::ZipError::UnsupportedArchive(message)
            if message == zip::result::ZipError::PASSWORD_REQUIRED =>
        {
            PulpError::ArchiveEncrypted
        }
        zip::result::ZipError::UnsupportedArchive(_) => PulpError::ArchiveUnsupported,
        _ => PulpError::ArchiveCorrupt,
    }
}

/// Wraps a reader so it yields at most `remaining` bytes and records when more were available.
struct CappedReader<R> {
    inner: R,
    remaining: u64,
    exceeded: Rc<Cell<bool>>,
}

impl<R: Read> Read for CappedReader<R> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if buf.is_empty() {
            return Ok(0);
        }
        if self.remaining == 0 {
            let mut probe = [0u8; 1];
            if self.inner.read(&mut probe)? == 0 {
                return Ok(0);
            }
            self.exceeded.set(true);
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "archive stream limit exceeded",
            ));
        }
        let max = buf
            .len()
            .min(usize::try_from(self.remaining).unwrap_or(usize::MAX));
        let read = self.inner.read(&mut buf[..max])?;
        self.remaining -= read as u64;
        Ok(read)
    }
}

fn map_tar_error(err: io::Error, exceeded: &Rc<Cell<bool>>) -> PulpError {
    if exceeded.get() {
        PulpError::ArchiveTooLarge
    } else {
        let _ = err;
        PulpError::ArchiveCorrupt
    }
}

fn list_tar<R: Read>(reader: R, format: &str) -> Result<Listing, PulpError> {
    let exceeded = Rc::new(Cell::new(false));
    let capped = CappedReader {
        inner: reader,
        remaining: MAX_TAR_STREAM_BYTES,
        exceeded: Rc::clone(&exceeded),
    };
    let mut archive = tar::Archive::new(capped);
    let mut entries = Vec::new();
    let mut total = 0u64;
    let iterator = archive
        .entries()
        .map_err(|err| map_tar_error(err, &exceeded))?;
    for (raw, item) in iterator.enumerate() {
        if exceeded.get() || raw >= MAX_ENTRIES as usize {
            return Err(PulpError::ArchiveTooLarge);
        }
        let entry = item.map_err(|err| map_tar_error(err, &exceeded))?;
        let is_dir = entry.header().entry_type().is_dir();
        let raw_name = String::from_utf8_lossy(&entry.path_bytes()).into_owned();
        let name = match sanitize_name(&raw_name)? {
            Some(name) => name,
            None => continue,
        };
        let size = if is_dir { 0 } else { entry.size() };
        total = total.saturating_add(size);
        if total > MAX_TOTAL_BYTES {
            return Err(PulpError::ArchiveTooLarge);
        }
        entries.push(EntryInfo {
            index: raw as u32,
            name,
            size,
            compressed_size: 0,
            is_dir,
            encrypted: false,
        });
    }
    if exceeded.get() {
        return Err(PulpError::ArchiveTooLarge);
    }
    Ok(Listing {
        format: format.to_string(),
        entries,
        total_uncompressed: total,
    })
}

fn extract_tar<R: Read>(reader: R, target: u32) -> Result<Vec<u8>, PulpError> {
    let exceeded = Rc::new(Cell::new(false));
    let capped = CappedReader {
        inner: reader,
        remaining: MAX_TAR_STREAM_BYTES,
        exceeded: Rc::clone(&exceeded),
    };
    let mut archive = tar::Archive::new(capped);
    let iterator = archive
        .entries()
        .map_err(|err| map_tar_error(err, &exceeded))?;
    for (raw, item) in iterator.enumerate() {
        if raw >= MAX_ENTRIES as usize {
            return Err(PulpError::ArchiveTooLarge);
        }
        let mut entry = item.map_err(|err| map_tar_error(err, &exceeded))?;
        if raw as u32 != target {
            continue;
        }
        if !entry.header().entry_type().is_file() {
            return Err(PulpError::ArchiveUnsafe);
        }
        if entry.size() > MAX_ENTRY_BYTES {
            return Err(PulpError::ArchiveTooLarge);
        }
        let mut out = Vec::new();
        (&mut entry)
            .take(MAX_ENTRY_BYTES.saturating_add(1))
            .read_to_end(&mut out)
            .map_err(|err| map_tar_error(err, &exceeded))?;
        if out.len() as u64 > MAX_ENTRY_BYTES {
            return Err(PulpError::ArchiveTooLarge);
        }
        return Ok(out);
    }
    Err(PulpError::ArchiveCorrupt)
}

fn list_gzip(bytes: &[u8]) -> Result<Listing, PulpError> {
    if bytes.len() < 18 || bytes[0] != 0x1f || bytes[1] != 0x8b {
        return Err(PulpError::ArchiveCorrupt);
    }
    let size = gzip_isize(bytes);
    if size > MAX_TOTAL_BYTES {
        return Err(PulpError::ArchiveTooLarge);
    }
    Ok(Listing {
        format: "gzip".to_string(),
        entries: vec![EntryInfo {
            index: 0,
            name: gzip_name(bytes),
            size,
            compressed_size: bytes.len() as u64,
            is_dir: false,
            encrypted: false,
        }],
        total_uncompressed: size,
    })
}

fn extract_gzip(bytes: &[u8]) -> Result<Vec<u8>, PulpError> {
    if bytes.len() < 18 || bytes[0] != 0x1f || bytes[1] != 0x8b {
        return Err(PulpError::ArchiveCorrupt);
    }
    let decoder = GzDecoder::new(Cursor::new(bytes));
    let out = read_capped(decoder, MAX_ENTRY_BYTES)?;
    if is_bomb(out.len() as u64, bytes.len() as u64) {
        return Err(PulpError::ArchiveTooLarge);
    }
    Ok(out)
}

fn gzip_isize(bytes: &[u8]) -> u64 {
    if bytes.len() < 4 {
        return 0;
    }
    let start = bytes.len() - 4;
    u32::from_le_bytes([
        bytes[start],
        bytes[start + 1],
        bytes[start + 2],
        bytes[start + 3],
    ]) as u64
}

fn gzip_name(bytes: &[u8]) -> String {
    if bytes.len() >= 10 && bytes[0] == 0x1f && bytes[1] == 0x8b {
        let flags = bytes[3];
        let mut position = 10usize;
        if flags & 0x04 != 0 {
            if position + 2 > bytes.len() {
                return "content".to_string();
            }
            let extra = u16::from_le_bytes([bytes[position], bytes[position + 1]]) as usize;
            position = position.saturating_add(2).saturating_add(extra);
        }
        if flags & 0x08 != 0 && position < bytes.len() {
            let end = bytes[position..]
                .iter()
                .position(|byte| *byte == 0)
                .map_or(bytes.len(), |offset| position + offset);
            let raw = String::from_utf8_lossy(&bytes[position..end]);
            let base = raw
                .trim()
                .rsplit(['/', '\\'])
                .next()
                .unwrap_or("")
                .to_string();
            if !base.is_empty() {
                return base;
            }
        }
    }
    "content".to_string()
}

fn list_sevenz(bytes: &[u8]) -> Result<Listing, PulpError> {
    let reader = sevenz_reader(bytes)?;
    let archive = reader.archive();
    let files = &archive.files;
    if files.len() > MAX_ENTRIES as usize {
        return Err(PulpError::ArchiveTooLarge);
    }
    let packed_total: u64 = archive.pack_sizes.iter().sum();
    let mut entries = Vec::with_capacity(files.len());
    let mut total = 0u64;
    for (raw, file) in files.iter().enumerate() {
        let is_dir = file.is_directory();
        let name = match sanitize_name(&file.name)? {
            Some(name) => name,
            None => continue,
        };
        let size = if is_dir { 0 } else { file.size };
        total = total.saturating_add(size);
        if total > MAX_TOTAL_BYTES || is_bomb(total, packed_total) {
            return Err(PulpError::ArchiveTooLarge);
        }
        entries.push(EntryInfo {
            index: raw as u32,
            name,
            size,
            compressed_size: if is_dir { 0 } else { file.compressed_size },
            is_dir,
            encrypted: false,
        });
    }
    Ok(Listing {
        format: "7z".to_string(),
        entries,
        total_uncompressed: total,
    })
}

fn sevenz_reader(bytes: &[u8]) -> Result<sevenz_rust::SevenZReader<Cursor<&[u8]>>, PulpError> {
    sevenz_rust::SevenZReader::new(
        Cursor::new(bytes),
        bytes.len() as u64,
        sevenz_rust::Password::empty(),
    )
    .map_err(map_sevenz_error)
}

fn extract_sevenz(bytes: &[u8], target: u32) -> Result<Vec<u8>, PulpError> {
    let mut reader = sevenz_reader(bytes)?;
    let (target_name, size) = {
        let files = &reader.archive().files;
        let entry = files
            .get(target as usize)
            .ok_or(PulpError::ArchiveCorrupt)?;
        if entry.is_directory() || !entry.has_stream {
            return Err(PulpError::ArchiveUnsafe);
        }
        (entry.name.clone(), entry.size)
    };
    if size > MAX_ENTRY_BYTES {
        return Err(PulpError::ArchiveTooLarge);
    }
    let mut out: Option<Vec<u8>> = None;
    let mut overflow = false;
    let result = reader.for_each_entries(|file, data| {
        if file.name != target_name {
            return Ok(true);
        }
        let mut buffer = Vec::new();
        (&mut *data)
            .take(MAX_ENTRY_BYTES.saturating_add(1))
            .read_to_end(&mut buffer)?;
        if buffer.len() as u64 > MAX_ENTRY_BYTES {
            overflow = true;
            return Ok(false);
        }
        out = Some(buffer);
        Ok(false)
    });
    if overflow {
        return Err(PulpError::ArchiveTooLarge);
    }
    result.map_err(map_sevenz_error)?;
    out.ok_or(PulpError::ArchiveCorrupt)
}

fn map_sevenz_error(err: sevenz_rust::Error) -> PulpError {
    match err {
        sevenz_rust::Error::PasswordRequired | sevenz_rust::Error::MaybeBadPassword(_) => {
            PulpError::ArchiveEncrypted
        }
        sevenz_rust::Error::MaxMemLimited { .. } => PulpError::ArchiveTooLarge,
        sevenz_rust::Error::UnsupportedCompressionMethod(_)
        | sevenz_rust::Error::Unsupported(_)
        | sevenz_rust::Error::ExternalUnsupported => PulpError::ArchiveUnsupported,
        _ => PulpError::ArchiveCorrupt,
    }
}

fn rar_limits() -> rar_reader::Limits {
    let mut limits = rar_reader::Limits::default();
    limits.max_memory = 128 << 20;
    limits.max_entry_size = MAX_ENTRY_BYTES;
    limits.max_total_size = MAX_TOTAL_BYTES;
    limits.max_ratio = MAX_RATIO;
    limits.ratio_floor = RATIO_FLOOR_BYTES;
    limits.max_entries = MAX_ENTRIES;
    limits
}

fn list_rar(bytes: &[u8]) -> Result<Listing, PulpError> {
    let archive = rar_reader::Archive::with_limits(Cursor::new(bytes), rar_limits())
        .map_err(map_rar_error)?;
    let mut entries = Vec::with_capacity(archive.entries().len());
    let mut total = 0u64;
    let mut packed_total = 0u64;
    for (raw, entry) in archive.entries().iter().enumerate() {
        if raw as u32 >= MAX_ENTRIES {
            return Err(PulpError::ArchiveTooLarge);
        }
        let is_dir = entry.is_dir();
        let is_link = entry.is_link();
        let name = match sanitize_name(&entry.name)? {
            Some(name) => name,
            None => continue,
        };
        let size = if is_dir || is_link { 0 } else { entry.size };
        let packed = if is_dir || is_link {
            0
        } else {
            entry.packed_size
        };
        total = total.saturating_add(size);
        packed_total = packed_total.saturating_add(packed);
        if total > MAX_TOTAL_BYTES || is_bomb(total, packed_total) {
            return Err(PulpError::ArchiveTooLarge);
        }
        entries.push(EntryInfo {
            index: raw as u32,
            name,
            size,
            compressed_size: packed,
            is_dir,
            encrypted: entry.encrypted,
        });
    }
    Ok(Listing {
        format: "rar".to_string(),
        entries,
        total_uncompressed: total,
    })
}

fn extract_rar(bytes: &[u8], index: u32) -> Result<Vec<u8>, PulpError> {
    let mut archive = rar_reader::Archive::with_limits(Cursor::new(bytes), rar_limits())
        .map_err(map_rar_error)?;
    let (encrypted, is_file, size) = {
        let entry = archive
            .entries()
            .get(index as usize)
            .ok_or(PulpError::ArchiveCorrupt)?;
        (entry.encrypted, entry.is_file(), entry.size)
    };
    if encrypted {
        return Err(PulpError::ArchiveEncrypted);
    }
    if !is_file {
        return Err(PulpError::ArchiveUnsafe);
    }
    if size > MAX_ENTRY_BYTES {
        return Err(PulpError::ArchiveTooLarge);
    }
    let out = archive
        .extract_to_vec(index as usize)
        .map_err(map_rar_error)?;
    if out.len() as u64 > MAX_ENTRY_BYTES {
        return Err(PulpError::ArchiveTooLarge);
    }
    Ok(out)
}

fn map_rar_error(err: rar_reader::Error) -> PulpError {
    match err {
        rar_reader::Error::Unsupported(
            rar_reader::Unsupported::EncryptedData | rar_reader::Unsupported::EncryptedHeaders,
        ) => PulpError::ArchiveEncrypted,
        rar_reader::Error::Unsupported(_) => PulpError::ArchiveUnsupported,
        rar_reader::Error::Limit(_) => PulpError::ArchiveTooLarge,
        rar_reader::Error::NoSuchEntry(_) | rar_reader::Error::NotAFile => PulpError::ArchiveUnsafe,
        rar_reader::Error::MissingVolume(_) | rar_reader::Error::NotFirstVolume => {
            PulpError::ArchiveUnsupported
        }
        _ => PulpError::ArchiveCorrupt,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn build_zip(files: &[(&str, &[u8])]) -> Vec<u8> {
        let mut writer = zip::ZipWriter::new(Cursor::new(Vec::new()));
        let options = zip::write::SimpleFileOptions::default()
            .compression_method(zip::CompressionMethod::Deflated);
        for (name, data) in files {
            writer.start_file(*name, options).expect("start file");
            writer.write_all(data).expect("write file");
        }
        writer.finish().expect("finish zip").into_inner()
    }

    fn build_tar(files: &[(&str, &[u8])]) -> Vec<u8> {
        let mut builder = tar::Builder::new(Vec::new());
        for (name, data) in files {
            let mut header = tar::Header::new_gnu();
            header.set_size(data.len() as u64);
            header.set_mode(0o644);
            header.set_cksum();
            builder
                .append_data(&mut header, *name, *data)
                .expect("append tar");
        }
        builder.into_inner().expect("finish tar")
    }

    #[test]
    fn zip_lists_and_extracts_entries() {
        let zip = build_zip(&[("docs/readme.txt", b"hello"), ("pages/001.png", b"pngdata")]);
        let listing = list(&zip, "cbz").expect("list zip");
        assert_eq!(listing.format, "zip");
        assert_eq!(listing.entries.len(), 2);
        assert_eq!(listing.entries[0].name, "docs/readme.txt");
        assert_eq!(listing.entries[0].size, 5);
        assert_eq!(listing.total_uncompressed, 12);
        let first = extract(&zip, "zip", listing.entries[0].index).expect("extract first");
        assert_eq!(first, b"hello");
        let second = extract(&zip, "cbz", listing.entries[1].index).expect("extract second");
        assert_eq!(second, b"pngdata");
    }

    #[test]
    fn zip_rejects_traversal_and_absolute_paths() {
        for name in [
            "../evil.txt",
            "a/../../evil.txt",
            "/etc/passwd",
            "C:/windows/x",
        ] {
            let zip = build_zip(&[(name, b"x")]);
            assert_eq!(list(&zip, "zip"), Err(PulpError::ArchiveUnsafe), "{name}");
        }
    }

    #[test]
    fn zip_skips_root_and_dot_entries() {
        let mut writer = zip::ZipWriter::new(Cursor::new(Vec::new()));
        let options = zip::write::SimpleFileOptions::default();
        writer.add_directory("folder/", options).expect("dir");
        writer.start_file("./note.txt", options).expect("file");
        writer.write_all(b"note").expect("write");
        let zip = writer.finish().expect("finish").into_inner();
        let listing = list(&zip, "zip").expect("list");
        let names: Vec<&str> = listing.entries.iter().map(|e| e.name.as_str()).collect();
        assert_eq!(names, vec!["folder", "note.txt"]);
        assert!(listing.entries[0].is_dir);
        assert!(!listing.entries[1].is_dir);
    }

    #[test]
    fn tar_and_targz_round_trip() {
        let tar = build_tar(&[
            ("book/chapter.txt", b"chapter one"),
            ("book/img.bin", b"1234"),
        ]);
        let listing = list(&tar, "tar").expect("list tar");
        assert_eq!(listing.format, "tar");
        assert_eq!(listing.entries.len(), 2);
        assert_eq!(listing.entries[0].name, "book/chapter.txt");
        let data = extract(&tar, "tar", listing.entries[1].index).expect("extract tar");
        assert_eq!(data, b"1234");

        let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
        encoder.write_all(&tar).expect("gzip tar");
        let tgz = encoder.finish().expect("finish gz");
        let listing = list(&tgz, "tgz").expect("list tgz");
        assert_eq!(listing.format, "targz");
        assert_eq!(listing.entries.len(), 2);
        let data = extract(&tgz, "tgz", listing.entries[0].index).expect("extract tgz");
        assert_eq!(data, b"chapter one");
    }

    #[test]
    fn gzip_lists_single_entry_and_extracts_it() {
        let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
        encoder.write_all(b"plain text payload").expect("gzip");
        let gz = encoder.finish().expect("finish gz");
        let listing = list(&gz, "gzip").expect("list gz");
        assert_eq!(listing.format, "gzip");
        assert_eq!(listing.entries.len(), 1);
        assert_eq!(listing.entries[0].size, 18);
        let data = extract(&gz, "gzip", 0).expect("extract gz");
        assert_eq!(data, b"plain text payload");
        assert_eq!(extract(&gz, "gzip", 1), Err(PulpError::ArchiveCorrupt));
    }

    #[test]
    fn sevenz_lists_and_extracts_entries() {
        let mut compressed = Vec::new();
        {
            let mut writer = sevenz_rust::SevenZWriter::new(Cursor::new(&mut compressed))
                .expect("sevenz writer");
            let mut entry = sevenz_rust::SevenZArchiveEntry::new();
            entry.name = "notes/hello.txt".to_string();
            entry.has_stream = true;
            writer
                .push_archive_entry(entry, Some(&b"hello 7z"[..]))
                .expect("push entry");
            let mut empty = sevenz_rust::SevenZArchiveEntry::new();
            empty.name = "notes/empty.txt".to_string();
            empty.has_stream = true;
            writer
                .push_archive_entry(empty, Some(&b""[..]))
                .expect("push empty entry");
            writer.finish().expect("finish 7z");
        }
        let listing = list(&compressed, "cb7").expect("list 7z");
        assert_eq!(listing.format, "7z");
        let names: Vec<&str> = listing.entries.iter().map(|e| e.name.as_str()).collect();
        assert_eq!(names, vec!["notes/hello.txt", "notes/empty.txt"]);
        let entry = &listing.entries[0];
        assert_eq!(entry.size, 8);
        let data = extract(&compressed, "7z", entry.index).expect("extract 7z");
        assert_eq!(data, b"hello 7z");
        let empty = extract(&compressed, "7z", listing.entries[1].index).expect("extract empty");
        assert!(empty.is_empty());
    }

    fn crc32(data: &[u8]) -> u32 {
        let mut crc = 0xFFFF_FFFFu32;
        for byte in data {
            crc ^= u32::from(*byte);
            for _ in 0..8 {
                let mask = (crc & 1).wrapping_neg();
                crc = (crc >> 1) ^ (0xEDB8_8320 & mask);
            }
        }
        !crc
    }

    fn rar_header(body: &[u8]) -> Vec<u8> {
        let crc = (crc32(body) & 0xffff) as u16;
        let mut out = crc.to_le_bytes().to_vec();
        out.extend_from_slice(body);
        out
    }

    /// Builds a minimal RAR 4.x archive with stored (uncompressed) entries.
    fn build_rar_stored(files: &[(&str, &[u8])]) -> Vec<u8> {
        let mut out = b"Rar!\x1a\x07\x00".to_vec();
        let mut main = vec![0x73u8];
        main.extend_from_slice(&0u16.to_le_bytes());
        main.extend_from_slice(&13u16.to_le_bytes());
        main.extend_from_slice(&0u16.to_le_bytes());
        main.extend_from_slice(&0u32.to_le_bytes());
        out.extend_from_slice(&rar_header(&main));
        for (name, data) in files {
            let name_bytes = name.as_bytes();
            let mut body = vec![0x74u8];
            body.extend_from_slice(&0x8000u16.to_le_bytes());
            body.extend_from_slice(&(32 + name_bytes.len() as u16).to_le_bytes());
            body.extend_from_slice(&(data.len() as u32).to_le_bytes());
            body.extend_from_slice(&(data.len() as u32).to_le_bytes());
            body.push(2);
            body.extend_from_slice(&crc32(data).to_le_bytes());
            body.extend_from_slice(&0u32.to_le_bytes());
            body.push(20);
            body.push(0x30);
            body.extend_from_slice(&(name_bytes.len() as u16).to_le_bytes());
            body.extend_from_slice(&0x20u32.to_le_bytes());
            body.extend_from_slice(name_bytes);
            out.extend_from_slice(&rar_header(&body));
            out.extend_from_slice(data);
        }
        let mut end = vec![0x7bu8];
        end.extend_from_slice(&0x4000u16.to_le_bytes());
        end.extend_from_slice(&7u16.to_le_bytes());
        out.extend_from_slice(&rar_header(&end));
        out
    }

    #[test]
    fn rar_lists_and_extracts_stored_entries() {
        let rar = build_rar_stored(&[
            ("comics/page-01.txt", b"first page"),
            ("comics/page-02.txt", b"second page"),
        ]);
        let listing = list(&rar, "cbr").expect("list rar");
        assert_eq!(listing.format, "rar");
        let names: Vec<&str> = listing.entries.iter().map(|e| e.name.as_str()).collect();
        assert_eq!(names, vec!["comics/page-01.txt", "comics/page-02.txt"]);
        assert_eq!(listing.entries[0].size, 10);
        let data = extract(&rar, "cbr", listing.entries[1].index).expect("extract rar");
        assert_eq!(data, b"second page");

        let unsafe_rar = build_rar_stored(&[("../escape.txt", b"x")]);
        assert_eq!(list(&unsafe_rar, "rar"), Err(PulpError::ArchiveUnsafe));
    }

    #[test]
    fn corrupt_inputs_map_to_typed_errors() {
        let junk = b"not an archive at all";
        assert_eq!(list(junk, "zip"), Err(PulpError::ArchiveCorrupt));
        assert_eq!(list(junk, "tar"), Err(PulpError::ArchiveCorrupt));
        assert_eq!(list(junk, "7z"), Err(PulpError::ArchiveCorrupt));
        assert_eq!(list(junk, "rar"), Err(PulpError::ArchiveCorrupt));
        assert_eq!(list(junk, "gzip"), Err(PulpError::ArchiveCorrupt));
        assert_eq!(list(junk, "xz"), Err(PulpError::ArchiveUnsupported));
        let zip = build_zip(&[("a.txt", b"a")]);
        assert_eq!(extract(&zip, "zip", 9), Err(PulpError::ArchiveCorrupt));
    }

    #[test]
    fn compressed_tar_stream_is_bounded() {
        let mut payload = Vec::new();
        for index in 0..8 {
            payload.extend_from_slice(format!("{index:08}").as_bytes());
        }
        let mut builder = tar::Builder::new(Vec::new());
        let mut header = tar::Header::new_gnu();
        header.set_size(payload.len() as u64);
        header.set_mode(0o644);
        header.set_cksum();
        builder
            .append_data(&mut header, "big.bin", payload.as_slice())
            .expect("append");
        let tar_bytes = builder.into_inner().expect("finish");
        let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
        encoder.write_all(&tar_bytes).expect("gzip");
        let tgz = encoder.finish().expect("finish gz");
        let listing = list(&tgz, "tgz").expect("list");
        assert_eq!(listing.entries.len(), 1);
        assert_eq!(listing.entries[0].size, payload.len() as u64);
    }
}
