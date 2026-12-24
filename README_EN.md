# RikkaM

**An open-source AI workspace for Android.**

Connect your preferred models, build personal assistants, and bring conversations, memory and files together in one app.

[简体中文](README.md) · English · [繁體中文](README_ZH_TW.md)

[Download](https://github.com/cs9527h/RikkaM/releases) · [Changelog](CHANGELOG_MATE.md) · [User guide](docs/MATE_USER_GUIDE.md) · [Issues](https://github.com/cs9527h/RikkaM/issues)

<!-- RELEASE-BLOCK:BEGIN -->
> **Latest stable release: v4.0.0** (2026-12-24 release)
>
> APK: [RikkaM-4.0.0.apk](https://github.com/cs9527h/RikkaM/releases/download/v4.0.0/RikkaM-4.0.0.apk) · 18.6 MB · universal (arm64-v8a + x86_64)
>
> SHA-256: `0772cfa3a36fa3720c7b997d1d0bdf433ae1c0563cea8ccab1ac6d8593dc94bf`
>
> Summary: RM4 multimodal rich workspace, universal science calculation and plotting, offline OCR resource pack, image task recovery and nine-language improvements.
>
> Details: [v4.0.0 release notes](docs/releases/4.0.0.md).
<!-- RELEASE-BLOCK:END -->

## Getting started

1. Download and install the APK from Releases.
2. Configure a model provider, endpoint and credentials in Settings.
3. Create an assistant and start chatting. See the [user guide](docs/MATE_USER_GUIDE.md).

## Core capabilities

| Area | Capabilities |
| --- | --- |
| Models | Direct OpenAI-, Gemini- and Claude-compatible APIs, DeepSeek, NewAPI and custom endpoints; no extra gateway required |
| Assistants | Custom models, avatars, personas and prompts; Markdown, TXT and JSON rule imports with configurable injection order |
| Chat | Conversation search, message branching, favorites, translation, text-to-speech, speech recognition and custom backgrounds |
| Memory | Local long-term memory extraction, organization, editing and recall; independent assistant memory settings |
| Files | Assistant-based attachment organization, search, filters, previews, export and reference-aware cleanup; separate avatar storage |
| Documents | Image zoom, PDF pages, text and Markdown previews, and text previews for DOCX, PPTX and EPUB |
| Migration | Local, WebDAV, S3 and automatic backups; imports from upstream RikkaHub, Chatbox, DeepSeek and Cherry Studio |
| Updates | Multiple download sources with fallback; SHA-256, package name, version code and signature verification |

## Data and migration

Full backups include settings, chats, attachments and API credentials in an ordinary ZIP archive. No passphrase or recovery key is required. Backups are not encrypted: store them securely and never share them publicly. Legacy encrypted backups are no longer supported. Full backups are not guaranteed to restore into upstream RikkaHub.

## Product and releases

- Built with Kotlin, Jetpack Compose and Material 3 Expressive, with ongoing work on usability, performance and reliability.
- Independent package name `com.rikkahub.mate`, signing and release pipeline; one universal arm64-v8a + x86_64 APK.
- Releases undergo automated tests, Lint, signature and upgrade checks. See release notes for physical-device testing and performance limitations.

## Development priorities

Ongoing work focuses on chat, memory, files, data safety and engineering quality. See the [roadmap](docs/OPTIMIZATION_PLAN.md) for planned work and acceptance criteria, not a list of shipped features.

[Development](docs/DEVELOPMENT.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

## Documentation

[Memory](docs/HISTORY_MEMORY.md) · [Release notes](docs/releases/) · [Quality ledger](docs/QUALITY_LEDGER.md) · [Backup architecture](docs/STANDALONE_BACKUP_ONLY.md)


[Documentation hub](docs/README.md) · [Product roadmap](docs/ROADMAP.md) · [Release policy](docs/RELEASE_POLICY.md) · [Brand guidelines](docs/BRAND.md)

## License

This project is a modified, independently maintained derivative of [RikkaHub](https://github.com/rikkahub/rikkahub); original copyright and attribution are retained.

[AGPL-3.0](LICENSE), retaining upstream RikkaHub copyright and attribution. Modifications and distributions must comply with the license.
