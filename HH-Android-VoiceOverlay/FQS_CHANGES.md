# Modifications FQS par rapport à OpenPhoneUse 0.0.10

Ce dossier `android/` part du dépôt open-source [OpenPhoneUse](https://github.com/joungminsung/openphoneuse)
(MIT), choisi comme fondation après analyse comparative avec notre propre module `HH.DeviceControl`
(voir `/CHANGELOG.md` et `/README.md` à la racine du dépôt pour l'historique de ce module, mis de côté
mais conservé pour référence). Sur quasiment tous les points (providers de modèle, OAuth Google en PKCE,
MCP client/serveur, routines via WorkManager, `RiskJudge`/`ConfirmPolicyGate`, `MemorySecrets`, `AppTips`,
`ScreenJournal`), leur implémentation était plus mature que la nôtre — on a choisi de partir de la leur
plutôt que de dupliquer ce travail.

Deux manques identifiés, corrigés ici :

## 1. Protection anti-tapjacking sur les cartes de confirmation

- `ui/theme/Controls.kt` : ajout de `Modifier.rejectTouchesWhenObscured()`, via `pointerInteropFilter`
  (seul point où Compose expose encore le `MotionEvent` brut, donc les flags
  `FLAG_WINDOW_IS_OBSCURED`/`FLAG_WINDOW_IS_PARTIALLY_OBSCURED`). Équivalent du
  `setFilterTouchesWhenObscured(true)` de l'ancien système de Vues, qui n'a pas d'équivalent direct
  en Compose.
- `ui/chat/CardViews.kt` : appliqué aux deux boutons Refuser/Autoriser de `ChatCardView` — les seuls qui
  valident une action `Sensitive`/`Destructive` côté modèle, donc la cible précise d'un tapjacking.

## 2. Chiffrement de `chat.db` (SQLCipher)

Le fichier peut contenir du texte lu dans d'autres apps (messages, notifications...) — mérite la même
précaution que la clé API/jeton OAuth, qui eux étaient déjà protégés par `SecretBox`/Keystore.

- **`chat/DbPassphrase.kt`** (nouveau) : génère une passphrase aléatoire une seule fois, scellée via
  `KeystoreSecretBox` (même convention que `LaunchToken` dans `ui/LaunchTargets.kt`), jamais en clair.
- **`chat/ChatDb.kt`** : `SQLiteOpenHelper`/`SQLiteDatabase` passent de `android.database.sqlite.*` à
  `net.sqlcipher.database.*` ; `readable`/`writable` appellent désormais
  `getReadableDatabase(passphrase)`/`getWritableDatabase(passphrase)`. `SQLiteDatabase.loadLibs(context)`
  appelé avant toute ouverture.
- **5 fichiers** qui référencent `chat.db` via `ChatDb` ont eu leur import `SQLiteDatabase` basculé vers
  `net.sqlcipher.database` pour correspondre au type réel retourné : `chat/SqliteChatRepository.kt`,
  `memory/SqliteMemoryStore.kt`, `phone/NotificationStore.kt`, `understand/SqlPort.kt`.
- **`usage/UsageStore.kt`** : base **volontairement laissée non chiffrée** — fichier séparé et
  indépendant (stats de requêtes/jour, pas de contenu de conversation), son propre
  `SQLiteOpenHelper` reste sur l'implémentation framework.
- Dépendances ajoutées dans `gradle/libs.versions.toml` + `app/build.gradle.kts` :
  `net.zetetic:android-database-sqlcipher:4.6.1`, `androidx.sqlite:sqlite:2.4.0`.

## ⚠️ Non vérifié dans cet environnement

Aucun SDK Android ni réseau Gradle/Maven disponible ici — rien de ce qui précède n'a pu être compilé ni
exécuté. Points à vérifier en priorité au premier build réel :
- Version exacte de `net.zetetic:android-database-sqlcipher` (4.6.1 non confirmée).
- Que `SQLiteDatabase.CONFLICT_REPLACE` (utilisé dans `NotificationStore.kt`) existe bien côté SQLCipher
  avec la même valeur que côté framework.
- Qu'aucun conflit de packaging de bibliothèque native (`.so`) n'apparaît entre SQLCipher et d'éventuelles
  autres dépendances natives du projet.
