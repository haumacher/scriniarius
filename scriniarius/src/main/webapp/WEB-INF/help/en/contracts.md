---
description: Contracts - what is to be paid again and again, which payments are expected and which did not come, creating a contract from a letter or a payment, a debit for several contracts, another amount than usual, a new amount in a letter, the annual bill and the advance payments, ending a contract.
order: 47
---

# Contracts

Electricity, insurance, membership: some things you pay again and again. Tell Scriniarius once what is agreed, and you see what is to be
paid next and what did not come.

A contract is a [dossier](doc:dossiers) with an [account](doc:accounts). Its documents and its payments are together, and it is in the tree
where you want it.

## Creating a contract

When a letter says what you have to pay again and again and there is no such contract, you are asked under
[open items](doc:open-items#new-contract). *Create* fills in what is in the letter, and the letter is put into the dossier of the contract.
You can do the same with every other document: *Create contract from this document* in its menu *More*. Letters read before this existed
do not ask by themselves.

From the bank, the quickest way is an open payment: open it and press *New contract*. Partner, number, amount and the first day are filled in. Check them,
choose the *Superordinate dossier* and press *Create*. The other open payments that belong to it follow by themselves.

Without a payment, press *New contract* above the tree of dossiers. A dossier you have becomes a contract with *Make it a contract* in the
menu *More*. A bank account cannot be a contract.

- *Partner* is who gets the money.
- *Number of the contract* and partner together are a [mark](doc:dossiers#marks): payments that name both are booked here, and documents that
  name both are filed here. You need no other mark. Without a number, everything of this partner belongs here. If the name of the partner has
  less than three letters, such as "O2", the number is needed.
- *First payment on* is the day from which the others are counted. If it is the 31st, the last day counts in shorter months.
- Leave *End* empty as long as the contract runs.

## Which payments are expected

Between the payments of the contract are calculated lines. Nothing of them is booked.

- **Payment expected:** the next one, and each earlier one of which nobody knows yet whether it came. Several for which statements
  are missing are one line.
- **Payment did not come,** in red: a [statement of the bank](doc:statements) covers the day and the five banking days after it, and the payment
  is not there. As long as the statement is missing, it is only expected, however long ago that is.
- **An open payment may be it:** a payment to the partner from that time is not assigned yet. Assign it.

The column *Plan* says which day a payment is for. *Not in the plan* stands at one that is for none, such as an additional payment. A payment may
come early or late, and one may be for several days.

The days are those since you have statements. What counts are the statements of the account the contract was last paid from. If it was never
paid, the statements of all bank accounts of the area have to cover the day.

The next payment of each contract is among the [dates](doc:dates), too.

## One debit for several contracts

An insurance company often debits several contracts at once. If the amount is exactly what the contracts named in the purpose expect around that
day, the payment is split over them by itself. If it names no number, all contracts of the partner that are due count, or the only one that
expects just this amount. A yearly contract counts only when its day is near.

If the amount does not fit, the payment is among the [open items](doc:open-items#payment-for-several-contracts). It also waits there if you have
entered only some of the contracts. Create the missing one, and the payment is split by itself.

## Another amount than usual

A payment that names a single contract is booked there whatever its amount. If it is another one than the contract expects, you are asked once
under [open items](doc:open-items#amount-differs-from-the-contract) whether that is the new amount.

## A new amount

When the contract gets more expensive, choose *New amount* in the menu *More* and say from when on it holds. Until then, the old one stays. If
a letter announces the new amount, you are [asked](doc:open-items#change-of-a-contract) and only have to press *Take over*. You
correct a wrong amount with *Edit contract*.

## The annual bill

An annual bill deducts what you have paid in advance. Only the rest is to be paid, and only the rest is an open invoice. When you pay it, it is
booked on the contract as an additional payment.

If the bill lies in the dossier of the contract and states its period, Scriniarius compares what it deducts with what you have paid in that
time. The document says whether that agrees or how much it differs. If it differs and all statements of that time are there, it is
an [open item](doc:open-items#advance-payments-differ-from-the-bill), too.

If you have paid too much, the document is a *Credit*: nothing is to be paid. When the money comes, it is booked on the contract, which has then
cost less, and the bill says *Refunded on*.

## Ending a contract

If a letter confirms the end, you are [asked](doc:open-items#change-of-a-contract). Otherwise, choose *Edit contract* and enter the *End*. Nothing is expected after it. The last debit may come up to 14 days later. One that comes later still
is not booked by itself, but is among the [open items](doc:open-items). Documents, such as the final bill, are still filed here.

*No longer a contract* makes it an ordinary dossier again. Its account and the payments stay.
