use hv_storage::secrets::{MemorySecretStore, SecretStore, SERVICE_X_COOKIES};
use hv_storage::MemorySecretStore as Reexported;

#[test]
fn memory_secret_store_isolates_and_overwrites() {
    let store: Reexported = MemorySecretStore::new();
    assert!(store.get(SERVICE_X_COOKIES, "alice").unwrap().is_none());
    store
        .set(SERVICE_X_COOKIES, "alice", b"auth_token=one")
        .unwrap();
    store
        .set(SERVICE_X_COOKIES, "bob", b"auth_token=two")
        .unwrap();
    assert_eq!(
        store.get(SERVICE_X_COOKIES, "alice").unwrap().as_deref(),
        Some(&b"auth_token=one"[..])
    );
    store
        .set(SERVICE_X_COOKIES, "alice", b"auth_token=updated")
        .unwrap();
    assert_eq!(
        store.get(SERVICE_X_COOKIES, "alice").unwrap().as_deref(),
        Some(&b"auth_token=updated"[..])
    );
    assert_eq!(store.len(), 2);
    assert!(store.delete(SERVICE_X_COOKIES, "alice").unwrap());
    assert!(!store.delete(SERVICE_X_COOKIES, "alice").unwrap());
    assert!(store.get(SERVICE_X_COOKIES, "alice").unwrap().is_none());
    assert_eq!(
        store.get(SERVICE_X_COOKIES, "bob").unwrap().as_deref(),
        Some(&b"auth_token=two"[..])
    );
}

#[test]
fn memory_secret_store_rejects_bad_keys() {
    let store = MemorySecretStore::new();
    assert!(store.set("", "a", b"x").is_err());
    assert!(store.set("s", " ", b"x").is_err());
    assert!(store.get("s\0", "a").is_err());
    assert!(store.delete(&"s".repeat(300), "a").is_err());
    assert!(store.is_empty());
}
