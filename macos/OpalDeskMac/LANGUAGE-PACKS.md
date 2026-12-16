# macOS language pack pilot

Preferences → Language shows a local system/default or an ordered list of up to three
languages. The verified bundled Traditional Chinese sample works offline and does not
require casting or change the system language. Its lightweight install toggle persists
whether the app uses the bundled asset. Uninstalling preserves the language order;
reinstalling restores its place. Missing text falls through each language independently.

The demo only permits five ordinary semantic keys, including a typed language count. System authorization, native
formatting, and other privileged UI keep compiled resources. A build may include
`MacReviewedLanguagePins.json` in its core resources as a list of
`{ "keyId", "publicKey", "sha256" }` pins (SPKI DER public keys encoded in standard
Base64 and exact envelope SHA-256). This enables manual import of only those reviewed
macOS .opalpack bytes that also pass signature/schema checks. Imported data is reverified
at launch. A local version/digest record prevents replacing verified bytes with an older
or distinct same-version package. The default build has no import anchors and makes no
network request. This pilot does not yet manage a remote catalog, translate arbitrary
keys, or offer the full range of CLDR cardinal rules. The sample fixture
generator uses a dedicated ephemeral test key; it should never sign a production pack.
