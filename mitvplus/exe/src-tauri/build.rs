fn main() {
    println!("cargo:rerun-if-env-changed=MITVPLUS_APP_VERSION");
    println!("cargo:rerun-if-env-changed=APP_VER");
    println!("cargo:rerun-if-env-changed=RELEASES_READ_TOKEN");

    let ver = std::env::var("MITVPLUS_APP_VERSION")
        .or_else(|_| std::env::var("APP_VER"))
        .ok()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| env!("CARGO_PKG_VERSION").to_string());
    println!("cargo:rustc-env=MITVPLUS_APP_VERSION={ver}");

    let token = std::env::var("RELEASES_READ_TOKEN")
        .unwrap_or_default()
        .trim()
        .to_string();
    println!("cargo:rustc-env=MITVPLUS_RELEASES_READ_TOKEN={token}");

    tauri_build::build()
}
