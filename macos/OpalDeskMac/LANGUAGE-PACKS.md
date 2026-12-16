# macOS language pack pilot

Preferences → Language shows a local system/default or an ordered list of up to three
languages. The verified bundled Traditional Chinese sample works offline and does not
require casting or change the system language. Its lightweight install toggle persists
whether the app uses the bundled asset. Uninstalling preserves the language order;
reinstalling restores its place. Missing text falls through each language independently.

The demo only permits its four ordinary semantic keys. System authorization, native
formatting, and other privileged UI keep compiled resources. It neither imports arbitrary
files nor fetches a production catalog. General community release support requires a
separate signed directory and durable verifier, a per-key argument schema and plural
rules, and full layout/UI testing for a broader set of languages. The sample fixture
generator uses a dedicated ephemeral test key; it should never sign a production pack.
