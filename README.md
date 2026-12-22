# Svartå FBK – hälytyssovellus

Palokunnan oma Android-sovellus hälytyksiin vastaamiseen.

- Lukee HÄKE-tekstiviestin vain hyväksytyistä numeroista ja vain, jos palokunnan omat yksiköt ovat mukana.
- Hälytyksen sisältö (tehtävä, osoite, lisäteksti, yksiköt) pysyy puhelimessa, eikä sitä lähetetä palvelimelle.
- Palvelimelle (Firebase, EU) menevät vain vastaukset, hälytyksen tunniste (HÄKE-aika), jäsenlista ja asetukset.
- Vastaukset poistuvat 24 tunnin kuluttua.

Jokainen push `main`-haaraan rakentaa allekirjoitetun APK:n ja julkaisee sen Releases-sivulle.
Sovellus tarkistaa päivitykset sieltä ja asentaa uuden version vanhan päälle.

Hakemistot:
- `app/` – Android-sovellus (Kotlin, Jetpack Compose)
- `firebase/firestore.rules` – tietokannan käyttöoikeudet
