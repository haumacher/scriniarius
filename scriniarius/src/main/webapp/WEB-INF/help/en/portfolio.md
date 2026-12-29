---
description: Portfolio - securities with their units, the first settlement, how a settlement and the money on the bank account find each other, a missing settlement, what was there before, splits and transfers, securities that are sold, entering a purchase or sale by hand.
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

## Settlement and bank account

The settlement says what was bought, the [statement of the bank account](doc:statements) that the money has moved. Both are one payment. It does
not matter which comes first, and a few days between trade and debit do not either.

As long as the statement is missing, the purchase says *Money still missing*. The units count already. You do not have to do anything.

If several debits are possible, you are [asked](doc:open-items#possible-duplicate). If the wrong one was taken, open the payment and choose
*Settlement does not belong here* in the menu *More*.

## What you see

The page of the portfolio lists the securities with their units, the last known price, its day, and the value at this price. The price is the last
one a document states. Scriniarius asks no exchange for prices.

The page of a security has a line for each purchase, sale and income: the units, the price of one, the money with all fees and taxes, and the
units after it. The day is that of the trade.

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
