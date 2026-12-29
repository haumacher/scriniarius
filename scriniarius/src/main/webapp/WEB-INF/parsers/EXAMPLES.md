# Examples of short parser scripts

Scripts for PDF documents of a bank that does not exist, as a start for a new one. The test `TestExamples`
runs them.

## A statement of a depot: one snapshot

```
doc -> {
	page = $doc.bankPage(0);
	title = $page.bankAnchorPrefix("Depotübersicht per ");
	depot = $page.bankValue(["Depot-Nr."]);
	day = $title.bankText().bankDate();
	// The total is the number below the table that is the sum of the values.
	table = $doc.bankPages().bankRoleTable({"quantity": ["Bestand"], "security": ["Papier"], "price": ["Kurs"], "value": ["Wert"]});
	total = bankRequire($table["total"], "the total below the table").bankNumber();
	positions = $table["rows"].map(row -> {
		"isin": bankRequire($row["security"].bankFindIsin(), "the ISIN of a position"),
		"name": $row["security"].bankLines().firstElement(),
		"quantity": $row["quantity"].bankNumber(),
		"price": $row["price"] == null ? null : $row["price"].bankNumber(),
		"value": $row["value"] == null ? null : $row["value"].bankNumber()
	});
	{
		"kind": "DepotStatement", "bank": "Beispielbank", "account": {"depot": $depot}, "date": $day,
		"fields": {"depotId": $depot, "statementDate": $day, "holder": $page.bankValue(["Inhaber"])},
		"snapshots": [{"account": {"depot": $depot}, "snapshotDate": $day, "totalValue": $total, "positions": $positions}],
		"checks": [
			bankCheckNear("sum of positions = total",
				"sum of positions", round($positions.map(p -> $p["value"] == null ? 0 : $p["value"]).sum(), 2),
				"total", $total, 0.01)
		]
	}
}
```

## A settlement: one balanced transaction

The values of the postings sum up to 0. For a sale all signs are the other way round, and the kind is `Sell`.

```
doc -> {
	page = $doc.bankPage(0);
	title = $page.bankAnchorPrefix("Abrechnung Wertpapierkauf");
	depot = $page.bankValue(["Depot-Nr."]);
	isin = $page.bankValue(["ISIN"]);
	name = $page.bankValue(["Papier"]);
	day = $page.bankValue(["Handelstag"]).bankDate();
	quantity = $page.bankValue(["Menge"]).bankNumber();
	price = $page.bankValue(["Ausführungskurs"]).bankNumber();
	gross = $page.bankValue(["Summe"]).bankNumber();
	fee = $page.bankValue(["Gebühr"]).bankNumber();
	total = $page.bankValue(["Zu Ihren Lasten"]).bankNumber();
	iban = $page.bankValue(["Konto"]).bankIban();
	{
		"kind": "Purchase", "bank": "Beispielbank", "account": {"depot": $depot}, "subject": $name, "date": $day,
		"fields": {"title": $title.bankText(), "tradeDate": $day, "grossValue": $gross, "total": $total},
		"transactions": [{
			"executedAt": $day,
			"kind": "Buy",
			"description": $title.bankText() + " " + $name,
			"postings": [
				{"account": {"depot": $depot, "isin": $isin, "name": $name}, "amount": $quantity, "value": $gross, "price": $price},
				{"account": {"category": "fee", "label": "Gebühr"}, "amount": $fee, "value": $fee},
				{"account": {"iban": $iban}, "amount": -$total, "value": -$total, "valueDate": $page.bankValue(["Valuta"]).bankDate()}
			]
		}],
		"checks": [
			bankCheckNear("quantity * price = sum", "quantity * price", round($quantity * $price, 2), "sum", $gross, 0.01),
			bankCheckNear("sum + fee = total", "sum + fee", round($gross + $fee, 2), "total", $total, 0.01)
		]
	}
}
```

## A statement of an account: one transaction per line, two snapshots

The opening balance is the snapshot of the day before the period. `bankKeyRows` and `bankNumberRows` give
each line the identity that keeps it from being booked twice.

```
doc -> {
	page = $doc.bankPage(0);
	period = $page.bankAnchorPrefix("Auszug für die Zeit vom ").bankText().bankDates();
	iban = $page.bankValue(["IBAN"]).bankIban();
	opening = $page.bankValue(["Stand zu Beginn"]).bankNumber();
	lastPage = $doc.bankPages().lastElement();
	closing = $lastPage.bankValue(["Stand am Ende"]).bankNumber();
	rows = $doc.bankPages()
		.bankRoleTable({"date": ["Buchungstag"], "text": ["Art"], "counterparty": ["Wer"], "value": ["Betrag"]})["rows"]
		.bankKeyRows(["date", "text", "counterparty", "value"], $iban)
		.bankNumberRows(false);
	{
		"kind": "AccountStatement", "bank": "Beispielbank", "account": {"iban": $iban}, "date": $period[1],
		"period": {"from": $period[0], "to": $period[1], "stated": true},
		"fields": {"rowCount": $rows.size()},
		"transactions": $rows.map(row -> {
			day = $row["date"].bankDate();
			amount = $row["value"].bankNumber();
			{
				"executedAt": $day,
				"description": $row["counterparty"],
				"postings": [{
					"account": {"iban": $iban}, "amount": $amount, "value": $amount, "bookingDate": $day,
					"bookingText": $row["text"], "counterparty": $row["counterparty"],
					"sourceLineHash": $row["rowKey"], "sourceLine": $row["rowNumber"]
				}]
			}
		}),
		"snapshots": [
			{"account": {"iban": $iban}, "snapshotDate": $period[0].bankAddDays(-1), "totalValue": $opening, "role": "opening"},
			{"account": {"iban": $iban}, "snapshotDate": $period[1], "totalValue": $closing, "role": "closing"}
		],
		"checks": [
			bankCheck("IBAN check digits", $iban.bankIbanValid(), $iban),
			bankCheckNear("opening balance + lines = closing balance",
				"opening balance + lines", round($opening + $rows.map(row -> $row["value"].bankNumber()).sum(), 2),
				"closing balance", $closing, 0.005)
		]
	}
}
```
