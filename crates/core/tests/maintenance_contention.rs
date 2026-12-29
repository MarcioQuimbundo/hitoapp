use hito_core::{
    CoreConfig, Credentials, DeleteOwnAccount, Error, HostDeviceId, migrate_existing, open,
    recover_existing_administrator, test_support::hang_guard::hang_guard,
};
use sqlx::{Connection, SqliteConnection, sqlite::SqliteConnectOptions};
use std::{path::PathBuf, time::Duration};
use tempfile::TempDir;

struct Installation {
    _directory: TempDir,
    database: PathBuf,
    version: i64,
}

fn credentials(username: &str) -> Credentials {
    Credentials {
        username: username.into(),
        password: format!("a long password for {username}"),
    }
}

async fn installation_without_administrator() -> Installation {
    let directory = tempfile::tempdir().unwrap();
    let database = directory.path().join("hito.db");
    let services = hang_guard(
        "maintenance contention fixture must open",
        open(CoreConfig::new(
            database.clone(),
            directory.path().join("music"),
            HostDeviceId::new("maintenance-contention").unwrap(),
        )),
    )
    .await
    .unwrap();
    let owner = services
        .identity
        .setup(credentials("previous-owner"))
        .await
        .unwrap();
    let actor = services.identity.authenticate(&owner.token).await.unwrap();
    services
        .identity
        .delete_own_account(
            &actor,
            DeleteOwnAccount {
                username: "previous-owner".into(),
                current_password: credentials("previous-owner").password,
                confirm_admin_loss: true,
            },
        )
        .await
        .unwrap();
    drop(actor);
    drop(services);
    let mut reader = open_reader(&database).await;
    let version = sqlx::query_scalar("SELECT max(version) FROM _sqlx_migrations")
        .fetch_one(&mut reader)
        .await
        .unwrap();
    reader.close().await.unwrap();
    Installation {
        _directory: directory,
        database,
        version,
    }
}

async fn open_reader(database: &PathBuf) -> SqliteConnection {
    let mut reader = SqliteConnection::connect_with(
        &SqliteConnectOptions::new()
            .filename(database)
            .busy_timeout(Duration::from_secs(5)),
    )
    .await
    .unwrap();
    sqlx::query("SELECT count(*) FROM users")
        .execute(&mut reader)
        .await
        .unwrap();
    reader
}

async fn hold_until_both_commands_wait(reader: SqliteConnection) {
    tokio::time::sleep(Duration::from_millis(300)).await;
    reader.close().await.unwrap();
}

#[tokio::test]
async fn migrations_waiting_for_the_same_database_take_turns() {
    let installation = installation_without_administrator().await;
    let reader = open_reader(&installation.database).await;
    let (first, second, ()) = tokio::join!(
        migrate_existing(installation.database.clone(), installation.version),
        migrate_existing(installation.database.clone(), installation.version),
        hold_until_both_commands_wait(reader),
    );
    assert_eq!(first.unwrap().applied_count, 0);
    assert_eq!(second.unwrap().applied_count, 0);
}

#[tokio::test]
async fn recoveries_waiting_for_the_same_database_create_one_administrator() {
    let installation = installation_without_administrator().await;
    let reader = open_reader(&installation.database).await;
    let recover = |username| {
        recover_existing_administrator(
            installation.database.clone(),
            installation.version,
            credentials(username),
        )
    };
    let (first, second, ()) = tokio::join!(
        recover("first-owner"),
        recover("second-owner"),
        hold_until_both_commands_wait(reader),
    );
    assert_ne!(first.is_ok(), second.is_ok());
    let mut reader = open_reader(&installation.database).await;
    let administrators: i64 = sqlx::query_scalar("SELECT count(*) FROM users WHERE admin=1")
        .fetch_one(&mut reader)
        .await
        .unwrap();
    reader.close().await.unwrap();
    assert_eq!(administrators, 1);
}

#[tokio::test]
async fn recovery_refuses_a_database_that_stays_in_use() {
    let installation = installation_without_administrator().await;
    let mut reader = open_reader(&installation.database).await;
    let result = hang_guard(
        "recovery must give up on a database that stays in use",
        recover_existing_administrator(
            installation.database.clone(),
            installation.version,
            credentials("new-owner"),
        ),
    )
    .await;
    assert!(matches!(result, Err(Error::Database(_))));
    let users: i64 = sqlx::query_scalar("SELECT count(*) FROM users")
        .fetch_one(&mut reader)
        .await
        .unwrap();
    reader.close().await.unwrap();
    assert_eq!(users, 0);
}
