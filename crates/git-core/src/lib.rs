//! Core Git, GitHub, and persistence engine for flessan/desktop.

pub mod branch_ops;
pub mod commit_ops;
pub mod diff;
#[cfg(feature = "embedded-git")]
pub mod embedded;
pub mod git_exec;
pub mod github;
pub mod history;
pub mod lfs;
pub mod model;
pub mod persist;
pub mod reflog;
pub mod remote_ops;
pub mod status;
pub mod submodule;
pub mod trailers;

pub use model::*;
pub use reflog::{BranchCheckout, PruneResult};
pub use submodule::{SubmoduleEntry, SubmoduleStatus};
pub use trailers::Trailer;
