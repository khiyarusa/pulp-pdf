//! Typed errors returned across the UniFFI boundary.

use thiserror::Error;

/// Errors returned across the UniFFI boundary.
///
/// Every variant maps to a human-readable message; Kotlin catches [`PulpError`] as a sealed
/// exception type. Errors are fieldless so the boundary stays flat and cheap.
#[derive(Debug, PartialEq, Eq, Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum PulpError {
    /// The bytes do not start with the Pulp annotation payload magic.
    #[error("not a Pulp annotation payload")]
    NotAnnotation,
    /// The payload version is not 1 (legacy 0.6) or 2 (current).
    #[error("unsupported annotation payload version")]
    UnsupportedVersion,
    /// The payload ended before every field could be read.
    #[error("annotation payload is truncated")]
    Truncated,
    /// The payload CRC32 does not match its contents.
    #[error("annotation payload checksum mismatch")]
    ChecksumMismatch,
    /// A length, count, enum ordinal or numeric field is invalid.
    #[error("annotation payload is malformed")]
    Malformed,
    /// The payload (or one of its fields) exceeds the hard size limit.
    #[error("annotation payload exceeds the size limit")]
    TooLarge,
    /// The reflowable document is corrupt or truncated beyond recovery.
    #[error("the document is damaged or incomplete")]
    ReflowCorrupt,
    /// The reflowable format or its compression/DRM variant is not supported.
    #[error("this book format or its protection is not supported")]
    ReflowUnsupported,
    /// The reflowable input exceeds Pulp's size limit.
    #[error("the document is larger than Pulp's safety limit")]
    ReflowTooLarge,
    /// The archive is damaged, truncated or not an archive of the claimed format.
    #[error("the archive is damaged or incomplete")]
    ArchiveCorrupt,
    /// The archive or one of its entries is password protected.
    #[error("this archive is password protected")]
    ArchiveEncrypted,
    /// The archive contains an entry path that could escape a directory when extracted.
    #[error("the archive contains an unsafe path")]
    ArchiveUnsafe,
    /// The archive or one of its entries exceeds Pulp's safety limits.
    #[error("the archive is larger than Pulp's safety limit")]
    ArchiveTooLarge,
    /// The archive format or its compression method is not supported.
    #[error("this archive format or its compression is not supported")]
    ArchiveUnsupported,
    /// The subtitle file is damaged or contains no readable cue.
    #[error("the subtitle file is damaged or empty")]
    SubtitleCorrupt,
    /// The subtitle file exceeds Pulp's size limit.
    #[error("the subtitle file is larger than Pulp's safety limit")]
    SubtitleTooLarge,
    /// The subtitle format is not supported.
    #[error("this subtitle format is not supported")]
    SubtitleUnsupported,
    /// The text document is not valid for the requested view (for example malformed JSON).
    #[error("the text document is malformed")]
    TextCorrupt,
    /// The text document exceeds Pulp's size limit.
    #[error("the text document is larger than Pulp's safety limit")]
    TextTooLarge,
    /// The search index bytes are damaged or from an unknown version.
    #[error("the search index is damaged or incomplete")]
    IndexCorrupt,
    /// The search index exceeds Pulp's size or document limit.
    #[error("the search index is larger than Pulp's safety limit")]
    IndexTooLarge,
}
