# Zadanie 2 - Crawl + grafowe bazy (Neo4j)

Implementacja wariantu **B (Ksiazki)**:
- crawler/scraper poziom 1: listy ksiazek (OpenLibrary `search.json`),
- crawler/scraper poziom 2: szczegoly ksiazki (OpenLibrary `works/{id}/editions.json`),
- min. 50 rekordow, deduplikacja, retry + timeout, paginacja, logowanie,
- import do Neo4j (constraint + batch insert),
- 5 zapytan Cypher,
- raport PDF.

Wspierane sa teraz oba warianty:
- `--variant=B` (Ksiazki, domyslny),
- `--variant=A` (Noclegi/Airbnb).

## Wymagania
- Java 21+ (sprawdzone na Java 22),
- Neo4j (opcjonalnie lokalnie, domyslnie `bolt://localhost:7687`),
- brak wymagan na globalny Maven, bo projekt ma `mvnw`.

## Uruchomienie
### 1) Build
```powershell
.\mvnw.cmd clean package
```

### 2) Run
```powershell
.\mvnw.cmd exec:java
```

### 3) Run z parametrami
```powershell
.\mvnw.cmd exec:java --% -Dexec.args="--variant=B --openLibraryQuery=science+fiction --openLibraryPageSize=30 --openLibraryEmail=student.project@example.com --maxPages=4 --maxRecords=60 --rateLimitMs=300 --editionThreshold=25 --yearThreshold=2018"
```

### 4) Run wariant A (Noclegi)
```powershell
.\mvnw.cmd exec:java --% -Dexec.args="--variant=A --maxPages=3 --maxRecords=50 --relationalAmenity=Wifi --priceThreshold=2000 --outputPdf=output/raport-zadanie2-a.pdf"
```

## Konfiguracja Neo4j
Mozesz ustawic przez ENV:
- `NEO4J_URI` (domyslnie `bolt://localhost:7687`)
- `NEO4J_USER` (domyslnie `neo4j`)
- `NEO4J_PASSWORD` (domyslnie `neo4j`)

Lub przez argumenty:
- `--neo4jUri=...`
- `--neo4jUser=...`
- `--neo4jPassword=...`

### Szybki start Neo4j przez Docker
```powershell
docker run -d --name zadanie2-neo4j -p 7474:7474 -p 7687:7687 -e NEO4J_AUTH=neo4j/zadanie2pass neo4j:5.26-community
```

Uruchomienie aplikacji z tym Neo4j:
```powershell
$env:NEO4J_URI='bolt://localhost:7687'
$env:NEO4J_USER='neo4j'
$env:NEO4J_PASSWORD='zadanie2pass'
.\mvnw.cmd exec:java --% -Dexec.args="--maxPages=3 --maxRecords=50 --outputPdf=output/raport-zadanie2.pdf --relationalCategory=Travel"
```

Zatrzymanie i usuniecie kontenera:
```powershell
docker rm -f zadanie2-neo4j
```

## Jak zobaczyc dane
### Neo4j Browser (GUI)
1. Otworz `http://localhost:7474`.
2. Zaloguj sie:
   - user: `neo4j`
   - haslo: `zadanie2pass` (lub Twoje ustawione w `NEO4J_AUTH`).
3. Wklej i uruchom przykladowe zapytania:

```cypher
MATCH (n) RETURN labels(n), count(*) ORDER BY count(*) DESC;
```

```cypher
MATCH (a:Author)-[:WROTE]->(b:Book)-[:IN_CATEGORY]->(c:Category)
RETURN a, b, c
LIMIT 50;
```

```cypher
MATCH (b:Book)
RETURN b.title, b.price, b.rating
ORDER BY b.rating DESC, b.price ASC
LIMIT 20;
```

```cypher
MATCH (h:Hotel)-[:LOCATED_IN]->(c:City)-[:IN_COUNTRY]->(country:Country)
RETURN h.name, c.name, country.name, h.price, h.rating, h.reviews
ORDER BY h.rating DESC, h.reviews DESC
LIMIT 20;
```

### Cypher-shell (terminal)
```powershell
docker exec zadanie2-neo4j cypher-shell -u neo4j -p zadanie2pass "MATCH (b:Book) RETURN count(b) AS books;"
```

```powershell
docker exec zadanie2-neo4j cypher-shell -u neo4j -p zadanie2pass "MATCH (a:Author)-[:WROTE]->(b:Book) RETURN a.name, count(b) AS books ORDER BY books DESC LIMIT 10;"
```

```powershell
docker exec zadanie2-neo4j cypher-shell -u neo4j -p zadanie2pass "MATCH (h:Hotel) RETURN count(h) AS hotels;"
```

## Wyniki
- Tabele zapytan Cypher sa wypisywane do konsoli.
- Raport PDF jest zapisywany do:
  - `output/raport-zadanie2.pdf` (wariant B),
  - `output/raport-zadanie2-a.pdf` (wariant A),
  - lub sciezka z `--outputPdf=...`.

## Uwaga dot. danych
OpenLibrary nie udostepnia cen rynkowych wprost, dlatego w wariancie B kolumna ceny
nie jest zapisywana ani pokazywana. W analizie wykorzystywane sa tylko pola
dostepne bezposrednio w danych zrodlowych (np. `edition_count`, `ratings_average`, `year`).

Wariant A korzysta z wynikow wyszukiwania i stron szczegolow Airbnb:
- poziom 1: lista wynikow + paginacja (`nextPageCursor`),
- poziom 2: wejscie na strone szczegolow obiektu (`/rooms/{id}`),
- pola: nazwa, miasto/kraj (parametry uruchomienia), cena, ocena, liczba opinii, typ, udogodnienia.

Wariant B korzysta z OpenLibrary:
- poziom 1: `https://openlibrary.org/search.json`,
- poziom 2: `https://openlibrary.org/works/{id}/editions.json`,
- naglowek `User-Agent` zawiera komunikat po angielsku:
  `This program is a university project and will not be run frequently`.
- dodatkowo wysylany jest naglowek `email` (wartosc z `--openLibraryEmail` lub `OPENLIBRARY_EMAIL`).

Jesli podajesz parametry z odstepami (np. `hotelCity`), uzyj cudzyslowu w `exec.args`, np. `--hotelCity=\"New York\"`.


