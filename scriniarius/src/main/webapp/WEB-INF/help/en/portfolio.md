---
description: Portfolio - securities with their units, the first settlement, how a settlement and the money on the bank account find each other, the gain and the return of each year, the purchases your units come from, what a sale has brought, a missing settlement, what was there before, splits and transfers, securities that are sold, entering a purchase or sale by hand.
order: 48
---

# Portfolio

A portfolio is a [dossier](doc:dossiers) with the number your bank gives it. Each security is a dossier below it, with its settlements and a
list of all purchases, sales and income. You enter nothing: the documents of the bank do it.

## The first settlement

Add a settlement, a statement of the portfolio or an export as any other [document](doc:adding). If no portfolio has its number yet, it waits in the
inbox. Press *New dossier*: name and number are filled in. *Create* books it, and everything else that waits for this number.

From then on, every document with this number is booked by itself. A security that is new gets its dossier, and so do *Income*, *Fees* and
*Taxes* below the portfolio as soon as they are needed. You can rename them, or choose others with *Edit dossier* at the portfolio.

A dossier you have becomes a portfolio with *Is a portfolio* under *Edit dossier*.

## What a settlement says

Open the document. Under *Stated by the bank*, you see what was read from the settlement: the security, the units, the price, the gross amount, each fee and
tax, the end amount and the day of payment. Scriniarius books exactly this. Before, it checks that units and price give the gross amount, and that
gross amount, fees and taxes give the end amount. If they do not, nothing is booked, and the reason is there and in the
[open items](doc:open-items#statement-not-booked).

## Settlement and bank account

The settlement says what was bought, the [statement of the bank account](doc:statements) that the money has moved. Both are one payment. It does
not matter which comes first, and a few days between trade and debit do not either.

As long as the statement is missing, the purchase says *Money still missing*. The units count already. You do not have to do anything. If the money
moved before the first statement you have, nothing is said there. Add an older statement, and both find each other.

If several debits are possible, you are [asked](doc:open-items#possible-duplicate). If the wrong one was taken, open the payment and choose
*Settlement does not belong here* in the menu *More*.

## What you see

The page of the portfolio lists the securities with their units, the last known price, its day, and the value at this price. The price is the last
one a document states. Scriniarius asks no exchange for prices.

The page of a security has a line for each purchase, sale and income: the units, the price of one, the money with all fees and taxes, and the
units after it. The day is that of the trade.

## Gain and return

*Gain* above the list, at the portfolio and at each security, shows a bar for each year and below it the numbers.

The gain of a year is the value at its end, minus the value at its start, minus what you have paid in, plus what you have taken out, plus dividends and
other income. Purchases count with their fees and sales after them. Taxes are not subtracted. They are on the account *Taxes*.

An example: you buy 3 units at 100 on March 1 and 5 at 110 on September 1, which is 850. At the end of the year, the 8 units are worth 120 each, that is
960. The gain is 110.

The return says what the money has brought in the year. Money counts for the part of the year it was there. In the example, 300 worked for ten months and 550 for
four. That is as much as 433 for the whole year, and 110 are 25.4 % of it. There is no return if the money was there for a month or less on average.

The portfolio is the sum of its securities, also of those you have sold.

### A year is empty

The value at the end of a year needs a price of its last day, or of the three bank days before. A statement of the portfolio has it, and so has the
settlement of a purchase or sale on these days. Scriniarius estimates nothing: without a price, this year and the next one have no gain. The line says which
one is missing. Add the statement, and both are there. *Together* does not need it and goes
until the last known price.

A year is empty, too, if a settlement is missing in it, or if nobody knows what units were worth that were transferred in.

The current year goes until the last known price. The line says until when.

If you had units before your first document, the first year begins on its day.

### Purchases and sales

The page of a security lists below the years the purchases your units come from: what they have cost, what they are worth at the last price, and the
difference. A sale takes the units you bought first. So does your bank for the taxes.

At *Sales* is what each has brought: the proceeds after fees, minus what the units had cost. If the bank states a gain, it is beside it. The two may differ, for
example if the bank does not count a fee. If nobody knows what the units had cost, there is no gain.

## A settlement is missing

Yearly statements and valuations say how many units you hold. They book nothing, but Scriniarius compares them with what is booked. If the units differ,
there is a red line, such as *Settlement missing* with +7. It counts from there on, and disappears when the settlement is added.

## What was there before

If you bought before your first document, the units of the first statement are a line *Opening holding*. If the document states what they
have cost, the line does, too. Otherwise nobody knows, and the column stays empty. Add the old settlements, and it disappears.

## Split, transfer, exchange

Notices of a split and of units that are transferred in or out change the units and no money. When a fund is merged into another one, the bank sends
two notices. They become one entry, which stands at both securities.

## Sold

When all units are sold, the security disappears from the tree and from the portfolio. *Show closed* above the tree and *Show sold ones* at the
portfolio bring it back. As long as a settlement is missing, it stays.

## Entering by hand

For a bank whose documents cannot be read, press *Add a security* in the menu *More* of the portfolio and then *Trade*. *Amount with all costs* is
what the bank account was charged or got. If this payment is there already, choose it instead of an account. A settlement
that is added later takes the place of what you have entered.

## Deleting and moving

If you delete a settlement, its purchase goes, and the debit is open again. If you restore it, both find each other as before. Moved to another
area, it is booked there as soon as a portfolio there has the number. The same document added twice is booked once.
