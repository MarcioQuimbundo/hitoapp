use crate::{Credentials, Error, Result, identity::recover_administrator_on, store::MIGRATOR};
use rand::Rng;
use sqlx::{
    Connection, SqliteConnection,
    sqlite::{SqliteConnectOptions, SqliteLockingMode},
};
use std::{
    ops::Range,
    path::{Path, PathBuf},
    time::{Duration, Instant},
};
use tracing::{Instrument, instrument::WithSubscriber};

const CLAIM_TIMEOUT: Duration = Duration::from_secs(2);
const CLAIM_RETRY_MS: Range<u64> = 10..50;
const SQLITE_BUSY: i32 = 5;

#[derive(Debug)]
pub struct MigrationOutcome {
    pub previous_version: i64,
    pub current_version: i64,
    pub applied_count: usize,
}

#[tracing::instrument(level = "info", skip_all, err(Debug), fields(maintenance_id = %uuid::Uuid::new_v4()))]
pub async fn migrate_existing(
    database: PathBuf,
    expected_version: i64,
) -> Result<MigrationOutcome> {
    tokio::spawn(
        migrate_owned(database, expected_version)
            .instrument(tracing::Span::current())
            .with_current_subscriber(),
    )
    .await
    .map_err(|_| Error::Internal("Database maintenance owner failed".into()))?
}

#[tracing::instrument(level = "info", skip_all, err(Debug), fields(maintenance_id = %uuid::Uuid::new_v4()))]
pub async fn recover_existing_administrator(
    database: PathBuf,
    expected_version: i64,
    credentials: Credentials,
) -> Result<()> {
    tokio::spawn(
        recover_existing_owned(database, expected_version, credentials)
            .instrument(tracing::Span::current())
            .with_current_subscriber(),
    )
    .await
    .map_err(|_| Error::Internal("Database maintenance owner failed".into()))?
}

async fn recover_existing_owned(
    database: PathBuf,
    expected_version: i64,
    credentials: Credentials,
) -> Result<()> {
    let started = Instant::now();
    let mut connection = open_existing_exclusive(&database).await?;
    let result = recover_on(&mut connection, expected_version, credentials).await;
    let closed = connection.close().await;
    tracing::info!(
        outcome = if result.is_ok() && closed.is_ok() {
            "complete"
        } else {
            "failed"
        },
        close_complete = closed.is_ok(),
        elapsed_ms = started.elapsed().as_millis() as u64,
        "Administrator recovery maintenance connection finished"
    );
    result?;
    closed?;
    Ok(())
}

async fn recover_on(
    connection: &mut SqliteConnection,
    expected_version: i64,
    credentials: Credentials,
) -> Result<()> {
    let recognizable: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM sqlite_schema WHERE type='table'
        AND name IN ('_sqlx_migrations','users','libraries','recordings','sync_events','installation_state')",
    )
    .fetch_one(&mut *connection)
    .await?;
    if recognizable != 6 {
        return Err(Error::Invalid(
            "Use an existing Hito database with the current schema".into(),
        ));
    }
    let applied: Vec<(i64, Vec<u8>, i64)> =
        sqlx::query_as("SELECT version, checksum, success FROM _sqlx_migrations ORDER BY version")
            .fetch_all(&mut *connection)
            .await?;
    let current_version = MIGRATOR.iter().last().map(|migration| migration.version);
    if current_version != Some(expected_version) {
        return Err(Error::Conflict(
            "The expected version is not the current Hito schema version".into(),
        ));
    }
    let expected: Vec<_> = MIGRATOR
        .iter()
        .map(|migration| (migration.version, migration.checksum.as_ref()))
        .collect();
    if applied.len() != expected.len()
        || applied.iter().zip(expected).any(
            |((version, checksum, success), (expected_version, expected_checksum))| {
                *version != expected_version
                    || checksum.as_slice() != expected_checksum
                    || *success != 1
            },
        )
    {
        return Err(Error::Conflict(
            "The database migration history does not match the expected Hito schema version".into(),
        ));
    }
    recover_administrator_on(connection, credentials).await
}

async fn open_existing_exclusive(database: &Path) -> Result<SqliteConnection> {
    let metadata = tokio::fs::symlink_metadata(database)
        .await
        .map_err(|_| Error::NotFound)?;
    if !metadata.is_file() {
        return Err(Error::Invalid(
            "Use an existing regular Hito database".into(),
        ));
    }
    let database = tokio::fs::canonicalize(database)
        .await
        .map_err(|_| Error::NotFound)?;
    let options = SqliteConnectOptions::new()
        .filename(database)
        .create_if_missing(false)
        .foreign_keys(true)
        .locking_mode(SqliteLockingMode::Exclusive)
        .busy_timeout(Duration::ZERO);
    let started = Instant::now();
    let mut attempts = 1_u32;
    loop {
        let mut connection = SqliteConnection::connect_with(&options).await?;
        let error = match claim_database(&mut connection).await {
            Ok(()) => {
                tracing::debug!(
                    attempts,
                    elapsed_ms = started.elapsed().as_millis() as u64,
                    "Database claimed for maintenance"
                );
                return Ok(connection);
            }
            Err(error) => error,
        };
        let _ = connection.close().await;
        if !is_busy(&error) || started.elapsed() >= CLAIM_TIMEOUT {
            tracing::info!(
                attempts,
                busy = is_busy(&error),
                elapsed_ms = started.elapsed().as_millis() as u64,
                "Database could not be claimed for maintenance"
            );
            return Err(error.into());
        }
        let pause = rand::thread_rng().gen_range(CLAIM_RETRY_MS);
        tokio::time::sleep(Duration::from_millis(pause)).await;
        attempts += 1;
    }
}

async fn claim_database(connection: &mut SqliteConnection) -> sqlx::Result<()> {
    let has_schema: bool = sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM sqlite_schema)")
        .fetch_one(&mut *connection)
        .await?;
    if !has_schema {
        return Ok(());
    }
    connection
        .begin_with("BEGIN EXCLUSIVE")
        .await?
        .commit()
        .await
}

fn is_busy(error: &sqlx::Error) -> bool {
    error
        .as_database_error()
        .and_then(|error| error.code()?.parse::<i32>().ok())
        .is_some_and(|code| code & 0xff == SQLITE_BUSY)
}

async fn migrate_owned(database: PathBuf, expected_version: i64) -> Result<MigrationOutcome> {
    let started = Instant::now();
    let mut connection = open_existing_exclusive(&database).await?;
    let result = migrate_on(&mut connection, expected_version).await;
    let closed = connection.close().await;
    tracing::info!(
        outcome = if result.is_ok() && closed.is_ok() {
            "complete"
        } else {
            "failed"
        },
        close_complete = closed.is_ok(),
        elapsed_ms = started.elapsed().as_millis() as u64,
        "Database maintenance connection finished"
    );
    let outcome = result?;
    closed?;
    Ok(outcome)
}

async fn migrate_on(
    connection: &mut SqliteConnection,
    expected_version: i64,
) -> Result<MigrationOutcome> {
    let recognizable: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM sqlite_schema WHERE type='table'
        AND name IN ('_sqlx_migrations','users','libraries','recordings','sync_events')",
    )
    .fetch_one(&mut *connection)
    .await?;
    if recognizable != 5 {
        return Err(Error::Invalid(
            "Use an existing Hito database with migration history".into(),
        ));
    }
    let applied: Vec<i64> =
        sqlx::query_scalar("SELECT version FROM _sqlx_migrations ORDER BY version")
            .fetch_all(&mut *connection)
            .await?;
    let previous_version = applied.last().copied().unwrap_or(0);
    if expected_version <= 0 || previous_version != expected_version {
        return Err(Error::Conflict(
            "The database migration version does not match the expected version".into(),
        ));
    }
    let expected: Vec<i64> = MIGRATOR
        .iter()
        .filter(|migration| migration.version <= expected_version)
        .map(|migration| migration.version)
        .collect();
    if expected.last() != Some(&expected_version) || applied != expected {
        return Err(Error::Invalid(
            "The database migration history is incomplete or unsupported".into(),
        ));
    }
    let invalid_success: bool = sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM _sqlx_migrations WHERE typeof(success) <> 'integer' OR success <> 1)",
    )
    .fetch_one(&mut *connection)
    .await?;
    if invalid_success {
        return Err(Error::Invalid(
            "The database migration history contains invalid success values".into(),
        ));
    }
    MIGRATOR.run_direct(&mut *connection).await?;
    let current_version = sqlx::query_scalar("SELECT max(version) FROM _sqlx_migrations")
        .fetch_one(connection)
        .await?;
    let outcome = MigrationOutcome {
        previous_version,
        current_version,
        applied_count: MIGRATOR.iter().count() - applied.len(),
    };
    tracing::info!(
        previous_version,
        current_version,
        applied_count = outcome.applied_count,
        "Embedded database migrations applied"
    );
    Ok(outcome)
}
