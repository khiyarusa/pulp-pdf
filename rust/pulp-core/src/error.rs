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
}
