# Forms for written parsers

What the language model is told about writing a parser: the sections "Kinds" to decide what a document is, and then only the form
of this kind, the functions for its file format and one example (`ParserDrafter`). Keep it short, each request pays for it. Kinds in
brackets at the end of a line are those the line is for; the model is told nothing of it for others.
A model that fills in a form itself (`FormFiller`) gets the kinds and the forms of its document, without the lines that have an
expression, and the section "Values instead of expressions". It has not said yet which kind it is, so the kinds in brackets stay.
`FormReader` reads the forms, and the test `TestExamples` runs the examples and compares the names of the entries.

## Kinds

- AccountStatement: periodic statement of a bank account with its old and new balance and all lines
- AccountExport: list of the lines of an account for a time somebody has chosen, mostly a CSV file
- DepotStatement: periodic statement of a securities account with all positions
- DepotValuation: all positions of a securities account on a day somebody has chosen
- Holding: details of one single position
- Purchase: settlement of an executed purchase of a security
- Sale: settlement of an executed sale or redemption of a security
- Dividend: credit of the dividend of a share
- Distribution: credit of what a fund pays out
- Interest: credit of the interest of a bond
- AdvanceTax: taxes on a fund that has paid out nothing ("Vorabpauschale")
- HoldingChange: units came in or went out without a trade, e.g. a transfer or a split
- CostReport: information about costs in a year
- OrderConfirmation: an order was accepted, but nothing is executed yet
- OrderCancellation: an order was deleted
- None: anything else

## Form of a settlement

- bank: name of the bank
- portfolio: number of the securities account
- isin, wkn, security: the security; security is its name
- day: date of the trade; of an income or a tax, the day of payment
- quantity: number of units, or the nominal value of a bond [Purchase, Sale, HoldingChange]
- quantity: the units the amount is paid for, or the nominal value of a bond; not units that are moved [Dividend, Distribution, Interest, AdvanceTax]
- price, priceCurrency: of one unit, or what one unit pays out. priceCurrency only if none is printed beside it: "EUR", or "%" for a price in percent
- gross: value or income before all charges, not the amount a tax is calculated from. One in another currency is taken as originalAmount, and exchangeRate converts it and the charges [Purchase, Sale, Dividend, Distribution, Interest, AdvanceTax]
- originalAmount, originalCurrency, exchangeRate: the gross amount in another currency, if it is printed beside that in EUR [Purchase, Sale, Dividend, Distribution, Interest, AdvanceTax]
- charges: everything between gross and net: fee, tax, or income (accrued interest) [Purchase, Sale, Dividend, Distribution, Interest, AdvanceTax]
- net: the amount in EUR finally paid or credited [Purchase, Sale, Dividend, Distribution, Interest, AdvanceTax]
- paymentDay, iban: value date of the net amount, and IBAN of the account it is paid from or to [Purchase, Sale, Dividend, Distribution, Interest, AdvanceTax]
- label: title of the document, without the security
- reference: number of the order or the transaction
- executionTime: date and time of the trade
- reinvested, reinvestedPrice: further units the net amount buys instead of being paid, and their price [Dividend, Distribution, Interest]
- movement, split, about: movement is the number of units with its sign, or whether they come: $doc.bankTextBeside("Booking") == "Received"; split is true for a split; about is the ISIN of a security the document names though none of its units is moved [HoldingChange]
- parts: only if a document may have several settlements

Checked: gross and charges give net to the cent, each from its own place, so no charge may be missing. Quantity * price = gross. No security and no settlement is left out.

## Form of a statement

- bank: name of the bank
- iban: of the account; leave it out if none is printed
- accountName: what the bank calls the account
- from, to: first and last day of the period; both may take its whole text, also of months, but no statement number. Without one, to is the day beside the new balance
- openingDay: day beside the old balance, only without a first day
- openingBalance, closingBalance: balance before the first and after the last line
- exportedAt: day of an export
- lines: the table with the lines; for each:
- lines.day: day of booking; lines.valueDay: value date; both may take a text with both days
- lines.amount: negative if money leaves the account
- lines.counterparty: who pays or is paid; lines.counterpartyAccount: their IBAN; lines.counterpartyBic
- lines.purpose: the whole text of the payment; lines.bookingText: what the bank calls the line, e.g. standing order
- lines.balance: balance after the line, if printed beside it
- lines.reference, lines.endToEndReference, lines.mandateReference, lines.creditorId: if printed

Checked: openingBalance + all amounts = closingBalance to the cent. All days are within the period.

## Form of holdings

- bank: name of the bank
- portfolio: number of the securities account
- day: the day the positions are of
- positions: the table with the positions; then for each position:
- positions.isin, positions.wkn, positions.name: the security
- positions.quantity: number of units, or the nominal value of a bond
- positions.price, positions.value, positions.cost: in EUR, only if they are printed so
- total: value of all positions; not of a Holding

There is one position and mostly no table: leave out the line positions and write positions.isin: $doc.bankTextBeside("ISIN") and so on. [Holding]

If each security has a block with labels instead of a row: positions: $doc.bankParts("Security no."). A block goes from this text to the next one; above: 2 adds the two lines above it. Then write $part instead of $row, with all functions of $doc: positions.quantity: $part.bankTextBeside("Units"). $part.bankLine(1) is its first line

Checked: quantity * price = value, and the values add up to total.

## Expressions

- "text": only for bank, label and priceCurrency, as each document has it: "Testbank eG"
- $doc.bankTextBeside("Date"): the text beside a label, or behind it: "Date: 1.2.2031"
- $doc.bankLineAmount("Costs"): the amount at the end of the line that begins so, with or without a currency behind it: "Costs (see page 2) ..... EUR 4,00-"
- $doc.bankTextBelow("ISIN"): the text below a header. Both give one line only; for a text on two, $doc.bankTextBeside("Name", lines: 2)
- $doc.bankTextAfter("credited on"): what follows some words within a text, also on the next line; bankTextAfter("from", before: "until") ends before other words
- In all of them, a label is the beginning of what is printed, on any page; ["Fee", "Costs"] is either label. If it is printed with different values, give a longer one, or add which: "first" or which: "last", or say where to look: $doc.bankLineAmount("Total", after: "Summary", before: "Taxes"). A text of before: that is not printed has no effect
- A label that is not printed gives nothing. That is an error only if the entry is mandatory or no document has it
- The entry takes what it needs from the text: "40 units" is a quantity, and "XX000TEST010/TEST01" may be given for isin and for wkn
- $doc.bankHas("corrected"): whether some words are printed
- $isin is the value of another entry, and any other name one for later use. bankNumberIn(text, 1) is the first number in a text, -1 the last one

## Expressions of a settlement

- $doc.bankCharges({"Tax on income": "tax", "Fee": "fee", "Tax refund": "tax received"}): the amounts at the end of all lines that begin with one of the labels, as far as they are printed. Each kind may be received, i.e. in favour of the customer: what lowers the fees is "fee received", tax paid back "tax received". Only this word says so, a printed minus has no effect. Name also those other documents may have
- parts: $doc.bankParts("Credit note"): a part for each settlement, from this text, or one of a list, to the next one. Entries printed in the parts use $part instead of $doc: isin: $part.bankTextBeside("ISIN")

## Expressions of a table

- $doc.bankRows(["Date", "Text", "Amount"]): the table with these headers over all pages. Name all its headers as they are printed; "Amount|Amount in EUR" stands for either. Their order does not matter. Balances, carry-overs and totals are left out by themselves, and the headers of another table end it. If one with the same headers comes before or follows: after: "Bookings", before: "Summary"
- $row["Text"]: the text below a header, with its line breaks, or nothing. If a header stands above another, both have the same text
- $row["Text"].bankLine(1): its first line; .bankLine(-1): its last one; .bankLinesFrom(2): all from the second one
- $row["Text"].bankTextAfter("Ref:", before: "Mandate:"): what follows some words in it
- bankDebitOrCredit($row["Debit"], $row["Credit"]): the amount, if there is a column for each. With a column for the sign: bankDebitOrCredit($row["Sign"] == "S" ? $row["Amount"] : null, $row["Sign"] == "H" ? $row["Amount"] : null)

## Values instead of expressions

- Copy each value as it is printed, with its sign and its currency: "1.234,50-", "EUR 20,00", "5.3.". Never convert, round, add up or translate anything. "" for what is not printed, and false or an empty list where the structure has one
- Each value is searched in the document, and one that is not there is refused. So never correct a number that seems to be wrong, and never give one that only follows from others
- A currency in a column of its own may be given with the amount or left out. Only one other than EUR has to be given
- bank, label, security, name and all texts of a line are copied, too. A text that goes on in the next line is one text, without the texts beside it
- bank: the one that has issued the document, if it names others, too
- settlements: one for each trade, income or movement with amounts of its own, mostly only one. Parts of one trade are none [Settlement]
- charges: each amount between gross and net once, with the text before it as label. received is true if it is in favour of the customer, such as a tax that is paid back; a printed minus alone does not say so. An empty list if there are none [Settlement]
- movement: in if the units come in, out if they go out; split is true only for a split; about is the ISIN of a security the document names though none of its units is moved [Settlement]
- lines: all lines of the account in the order they are printed, none left out, none twice, also those of the last page. Old and new balances, carry-overs and totals are no lines. Every text, IBAN and number of a line is printed beside it, not beside the next one [Statement]
- lines.amount: if only a column or a word says that money leaves the account, put a minus before the amount [Statement]
- positions: all of them in the order they are printed [Holdings]

## Expressions of a text file

- The cells of a line are its texts: a header line gives the table, bankTextBeside("Account") the cell behind another one

## Example of a settlement as PDF

```
bank: "Beispielbank"
portfolio: $doc.bankTextBeside("Depot-Nr.")
isin: $doc.bankTextBeside("ISIN")
security: $doc.bankTextBeside("Papier")
label: "Mitteilung über einen Ertrag"
day: $doc.bankTextBeside("Zahltag")
quantity: $doc.bankTextBeside("Menge")
price: $doc.bankTextBeside("Satz")
gross: $doc.bankLineAmount("Ertrag brutto")
charges: $doc.bankCharges({"Kapitalertragsteuer": "tax", "Solidaritätszuschlag": "tax", "Kirchensteuer": "tax", "Entgelt": "fee"})
net: $doc.bankLineAmount("Auszuzahlen")
paymentDay: $doc.bankTextAfter("Wert vom")
iban: $doc.bankTextBeside("Konto")
```

## Example of a statement as PDF

```
bank: "Beispielbank"
iban: $doc.bankTextBeside("IBAN")
from: $doc.bankTextAfter("Auszug für die Zeit vom")
to: $doc.bankTextAfter("Auszug für die Zeit vom")
openingBalance: $doc.bankLineAmount("Stand zu Beginn")
closingBalance: $doc.bankLineAmount("Stand am Ende")
lines: $doc.bankRows(["Buchungstag", "Was", "Betrag"])
lines.day: $row["Buchungstag"]
lines.amount: $row["Betrag"]
lines.counterparty: $row["Was"].bankLine(1)
lines.purpose: $row["Was"].bankLinesFrom(2)
```

## Example of holdings as PDF

```
bank: "Beispielbank"
portfolio: $doc.bankTextBeside("Depot-Nr.")
day: $doc.bankTextAfter("Vermögen im Depot, Stand")
positions: $doc.bankRows(["Menge", "Papier", "Einzelpreis", "Wert"])
positions.isin: $row["Papier"]
positions.name: $row["Papier"].bankLine(1)
positions.quantity: $row["Menge"]
positions.price: $row["Einzelpreis"]
positions.value: $row["Wert"]
total: $doc.bankLineAmount("Vermögen gesamt")
```

## Example of a statement as text file

```
bank: "Beispielbank"
iban: $doc.bankTextBeside("Konto")
exportedAt: $doc.bankTextBeside("Stand")
closingBalance: $doc.bankTextBeside("Saldo")
lines: $doc.bankRows(["Buchung", "Name", "Zweck", "Betrag"])
lines.day: $row["Buchung"]
lines.amount: $row["Betrag"]
lines.counterparty: $row["Name"]
lines.purpose: $row["Zweck"]
```

## Example of holdings as text file

```
bank: "Beispielbank"
portfolio: $doc.bankTextBeside("Depot")
day: $doc.bankTextBeside("Stand")
positions: $doc.bankRows(["ISIN", "Name", "Menge", "Wert"])
positions.isin: $row["ISIN"]
positions.name: $row["Name"]
positions.quantity: $row["Menge"]
positions.value: $row["Wert"]
total: $doc.bankTextBeside("Summe")
```

## Example of a settlement as text file

```
bank: "Beispielbank"
portfolio: $doc.bankTextBeside("Depot")
isin: $doc.bankTextBeside("ISIN")
security: $doc.bankTextBeside("Papier")
day: $doc.bankTextBeside("Ausgeführt")
quantity: $doc.bankTextBeside("Menge")
gross: $doc.bankTextBeside("Warenwert")
charges: $doc.bankCharges({"Entgelt": "fee"})
net: $doc.bankTextBeside("Sie zahlen")
iban: $doc.bankTextBeside("Konto")
```
