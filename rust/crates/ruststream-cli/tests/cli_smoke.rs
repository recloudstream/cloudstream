use std::process::Command;

#[test]
fn cli_search_returns_valid_json_results() {
    let bin = env!("CARGO_BIN_EXE_ruststream-cli");
    let output = Command::new(bin)
        .args(["search", "matrix"])
        .output()
        .expect("failed to execute ruststream-cli");

    assert!(output.status.success(), "stderr: {}", String::from_utf8_lossy(&output.stderr));
    let stdout = String::from_utf8_lossy(&output.stdout);
    let parsed: serde_json::Value = serde_json::from_str(&stdout).expect("stdout must be valid JSON");
    let arr = parsed.as_array().expect("search output must be a JSON array");
    assert!(!arr.is_empty());
    assert!(arr[0]["name"].as_str().unwrap().contains("matrix"));
}

#[test]
fn cli_load_and_links_return_valid_json() {
    let bin = env!("CARGO_BIN_EXE_ruststream-cli");
    let load_out = Command::new(bin)
        .args(["load", "https://mock.ruststream.test/movie/1"])
        .output()
        .expect("failed to execute load");
    assert!(load_out.status.success());
    let load_json: serde_json::Value =
        serde_json::from_slice(&load_out.stdout).expect("load output must be valid JSON");
    assert_eq!(load_json["apiName"], "MockProvider");

    let links_out = Command::new(bin)
        .args(["links", "ep-1"])
        .output()
        .expect("failed to execute links");
    assert!(links_out.status.success());
    let links_json: serde_json::Value =
        serde_json::from_slice(&links_out.stdout).expect("links output must be valid JSON");
    assert!(!links_json.as_array().unwrap().is_empty());
}
