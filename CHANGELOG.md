# Changelog

All notable changes. The section of a version becomes its release notes.

## [Unreleased]

## [0.1.0]

First test version for the device. Nothing is moved or deleted yet: the app signs in to Google Keep, Amazon Alexa and Bring!, shows previews and can add a test item to Bring!.

### Added
- Connect Google Keep: sign-in entirely inside the app (K1), local copy of the lists and preview of the inbox list (K2).
- Connect Amazon Alexa: sign-in inside the app, read the shopping list (A1).
- Connect Bring!: sign-in with e-mail and password (the password is not stored), choose the target list, add a test item. Item texts are matched against Bring!'s article catalog in the list's language, quantities such as "2 Liter" become the specification (B).
- Credentials encrypted with an Android Keystore key, excluded from backups and device transfer.
- Signed releases via GitHub Actions with a fixed key, so updates install over the existing app.
- English user interface, German when the phone is set to German.
