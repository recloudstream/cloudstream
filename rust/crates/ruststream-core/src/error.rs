use thiserror::Error;

/// Unified error type for RustStream core, networking, parsing, and plugin operations.
#[derive(Debug, Clone, Error, PartialEq, Eq)]
pub enum RustStreamError {
    #[error("error loading content: {0}")]
    ErrorLoading(String),

    #[error("network error: {0}")]
    Network(String),

    #[error("parse error: {0}")]
    Parse(String),

    #[error("not found: {0}")]
    NotFound(String),

    #[error("unsupported operation: {0}")]
    Unsupported(String),
}
