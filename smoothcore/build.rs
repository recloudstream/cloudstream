fn main() {
    let os = std::env::var("CARGO_CFG_TARGET_OS").unwrap();
    if os == "android" {
        println!("cargo:rustc-link-lib=GLESv3");
        println!("cargo:rustc-link-lib=log");
        // Android 15+ memakai page size 16 KB
        println!("cargo:rustc-link-arg=-Wl,-z,max-page-size=16384");
    } else {
        // Hanya untuk pengujian di Linux desktop
        println!("cargo:rustc-link-arg=-l:libGLESv2.so.2");
        println!("cargo:rustc-link-arg=-l:libEGL.so.1");
    }
    println!("cargo:rerun-if-changed=build.rs");
}
