package fi.svartafbk.halytys.data

/** Pelastustoimen tehtäväkoodit (hätäkeskuksen tehtäväluokat). Näytetään koodin numeron rinnalla. */
private val CODES: Map<String, String> = """
103 Automaattinen palohälytys
104 Ilmoitinlaitehälytys: säteilyhälytys
105 Ilmoitinlaitehälytys: hissihälytys
106 Ilmoitinlaitehälytys: laitevika
107 Ilmoitinlaitehälytys: yhteysvika
108 Ilmoitinlaitehälytys: huolto
200 Tieliikenneonnettomuus: muu tai onnettomuuden uhka
201 Tieliikenneonnettomuus; peltikolari, suistuminen
202 Tieliikenneonnettomuus; pieni
203 Tieliikenneonnettomuus; keskisuuri
204 Tieliikenneonnettomuus; suuri
205 Tieliikenneonnettomuus; eläin osallisena
206 Tieliikenneonnettomuus maan alla; pieni
207 Tieliikenneonnettomuus maan alla; keskisuuri
208 Tieliikenneonnettomuus maan alla; suuri
210 Raideliikenneonnettomuus; muu
211 Raideliikenneonnettomuus; peltikolari
212 Raideliikenneonnettomuus; pieni
213 Raideliikenneonnettomuus; keskisuuri
214 Raideliikenneonnettomuus; suuri
215 Raideliikenneonnettomuus; eläin osallisena
216 Raideliikenneonnettomuus maan alla; pieni
217 Raideliikenneonnettomuus maan alla; keskisuuri
218 Raideliikenneonnettomuus maan alla; suuri
220 Vesiliikenneonnettomuus; muu
221 Vesiliikenneonnettomuus; pieni
222 Vesiliikenneonnettomuus; keskisuuri
223 Vesiliikenneonnettomuus; suuri
231 Ilmaliikenneonnettomuus; pieni
232 Ilmaliikenneonnettomuus; keskisuuri
233 Ilmaliikenneonnettomuus; suuri
234 Ilmaliikenneonnettomuusvaara; pieni
235 Ilmaliikenneonnettomuusvaara; keskisuuri
236 Ilmaliikenneonnettomuusvaara; suuri
271 Maastoliikenneonnettomuus
401 Rakennuspalo; pieni
402 Rakennuspalo; keskisuuri
403 Rakennuspalo; suuri
404 Rakennuspalo maan alla; pieni
405 Rakennuspalo maan alla; keskisuuri
406 Rakennuspalo maan alla; suuri
411 Liikennevälinepalo; pieni
412 Liikennevälinepalo; keskisuuri
413 Liikennevälinepalo; suuri
414 Liikennevälinepalo maan alla; pieni
415 Liikennevälinepalo maan alla; keskisuuri
416 Liikennevälinepalo maan alla; suuri
420 Savuhavainto / tarkastustehtävä
421 Maastopalo; pieni
422 Maastopalo; keskisuuri
423 Maastopalo; suuri
424 Turvetuotantoaluepalo; pieni
425 Turvetuotantoaluepalo; keskisuuri
426 Turvetuotantoaluepalo; suuri
431 Tulipalo muu; pieni
432 Tulipalo muu; keskisuuri
433 Tulipalo muu; suuri
434 Tulipalo muu, maan alla; pieni
435 Tulipalo muu, maan alla; keskisuuri
436 Tulipalo muu, maan alla; suuri
441 Räjähdys / sortuma; pieni
442 Räjähdys / sortuma; keskisuuri
443 Räjähdys / sortuma; suuri
444 Räjähdys- / sortumavaara
451 Vaarallisen aineen onnettomuus; pieni
452 Vaarallisen aineen onnettomuus; keskisuuri
453 Vaarallisen aineen onnettomuus; suuri
455 Vaarallisen aineen onnettomuus; vaara
456 Ydinvoimalaitos: varautumistilanne
457 Ydinvoimalaitos: laitoshätätilanne
458 Ydinvoimalaitos: yleishätätilanne
461 Vahingontorjunta; pieni
462 Vahingontorjunta; keskisuuri
463 Vahingontorjunta; suuri
471 Öljyvahinko / ympäristöonnettomuus; maalla, pieni
472 Öljyvahinko / ympäristöonnettomuus; maalla, keskisuuri
473 Öljyvahinko / ympäristöonnettomuus; maalla, suuri
474 Öljyvahinko / ympäristöonnettomuus; vesistössä, pieni
475 Öljyvahinko / ympäristöonnettomuus; vesistössä, keskisuuri
476 Öljyvahinko / ympäristöonnettomuus; vesistössä, suuri
477 Öljyvahinko / ympäristöonnettomuus; vaara
480 Ihmisen pelastaminen; muu
481 Ihmisen pelastaminen; etsintä
482 Ihmisen pelastaminen; avunanto
483 Ihmisen pelastaminen; vedestä
484 Ihmisen pelastaminen; pintapelastus
485 Ihmisen pelastaminen; maastosta
486 Ihmisen pelastaminen; puristuksista
487 Ihmisen pelastaminen; ylhäältä / alhaalta
490 Onnettomuustilanne maanpäällä (epäselvä, koodi tarkentuu)
550 Avunanto; muu
551 Avunanto; virka-apu toiselle viranomaiselle
552 Avunanto; tarkistus tms. tehtävä
553 Avunanto; uhka- / varuillaolotehtävä
554 Avunanto; tarkistus- / varmistustehtävä
580 Eläintehtävä; muu
581 Eläintehtävä; eläimen pelastaminen
901 Pelastustoimi poikkeusoloissa
""".trim().lines().associate { it.substringBefore(' ') to it.substringAfter(' ') }

/** Tehtäväkoodin nimi, tai tyhjä jos koodia ei tunneta. */
fun codeName(code: String): String = CODES[code.trim()] ?: ""
