# Studio unification

Status: source audit; integration and build not yet verified.

Base: image-anarquee-android@889978cbdf2fbc8e25a43f6aea6c4b701a80d7cd.

## Approved scope
Studio WideNet, iMAG3 Next and Next Release, Phone Host, Licensing Preview, Archive Desk Studio, Archive Launch Desk, AffiliateFlow public/private, Bookloom, ACID Camera, Pocket Archive Bridge.

Excluded: Classyassvintage, Seattle Smurfhunters, DocAtlas, Inkloom, Magic Mead Studio. Do not modify their repositories.

## Source baselines
- bookloom-android@e4f61b1fd3c94ff534d7df4b5c152d7b8b79445a
- pocket-archive-bridge@4c2196895eaacc9e18649cec3b58a773642a8b46
- archive-launch-desk@58f0037f18218f524e222b79dec0f317d0f5d1c7
- affiliateflow-pro@9ce96f83d76dd790767b30c91422f5f538208dfa

## Integration gates
1. Compare IA Next ZIP and branch implementations; preserve existing behavior.
2. Bookloom: native internal activity, resource namespace audit, TTS query, API 26 compatibility guard, shared asset import/export.
3. Bridge: reconcile NanoHTTPD dependency and existing Phone Host; avoid duplicate listeners and unintended public exposure.
4. Reconcile AffiliateFlow editions and Archive Launch Desk feeds; keep private credentials out of public artifacts.
5. Verify actual application ID: build.sh defaults to studio.ellis.archivedesk.next, not manifest package studio.ellis.archivedesk.studio. Check installed APK certificate and version before changing identity.
6. Build and test on branch; verify data migration, permissions, navigation, shared storage and Android 16 behavior before merging main.

Do not claim integration complete until compilation and runtime checks pass. Preserve original apps and data until migration is verified.
