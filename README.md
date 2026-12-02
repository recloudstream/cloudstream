# RustStream

<p align="left">
  <img src="logo.jpg" alt="RustStream Logo" width="220" />
</p>

**⚠️ Warning: By default, this app doesn't provide any video sources; you have to install extensions to add functionality to the app.**

## Table of Contents

- [About](#about)
- [Features](#features)
- [Building & Testing (Rust)](#building--testing-rust)
- [Copyright Note](#copyright-note)

## About

**RustStream is a media center written in Rust that prioritizes and emphasizes complete freedom and flexibility for users and developers.**

RustStream is an extension-based multimedia player with tracking support (a full Rust rewrite of CloudStream targeting Desktop and Android). There are extensions to view videos from:

- [Librevox (audio-books)](https://librivox.org/)
- [YouTube](https://www.youtube.com/)
- [Twitch](https://www.twitch.tv/)
- [iptv-org (A collection of publicly available IPTV channels from all over the world)](https://github.com/iptv-org/iptv)
- [nginx](https://nginx.org/)
- And more...

**Please don't create illegal extensions or use any that host any copyrighted media.**

## Features

- **AdFree**, no ads whatsoever
- No tracking/analytics
- Bookmarks & watch history
- Desktop, Phone, and TV support
- Chromecast
- Sandboxed WebAssembly extension system for personal customization

## Building & Testing (Rust)

The Rust workspace lives under [`rust/`](rust/Cargo.toml):

```bash
cargo test --manifest-path rust/Cargo.toml --workspace
cargo run --manifest-path rust/Cargo.toml -p ruststream-cli -- search "test"
```

## Copyright Note

Extensions and third-party sources are not officially moderated or endorsed by RustStream; if you are a copyright owner and identify an extension that breaches your copyright, please contact the extension repository maintainer.
