---
description: Accounts and payments of dossiers - giving a dossier an account, entering a payment, assigning it to an account, splitting it over several, open payments, the invoice of a payment, what a dossier has cost in each year, and deleting payments and accounts.
order: 45
---

# Accounts and payments

A dossier can have an account. It then keeps what was paid beside its documents: what the repairs of the house have cost, or what
is on the current account. A dossier without an account stays as it is.

A payment has two sides: where the money comes from, and what it is for. You pay 80 € at the DIY store: "Current account" has 80 €
less, "Repairs" has 80 € more.

## Giving a dossier an account

Tick *With account* when you create a [dossier](doc:dossiers#creating-a-dossier). For one you have, choose *Edit dossier* in the menu
*More*, press *Edit*, tick it and press *Save*.

- *Currency* is a code such as EUR. A payment stays within one currency.
- *Has a balance* is for a bank account: the money you have. It is also for money you have lent, such as "Lent to Toni": it is no
  expense, and the balance says what is still to come back. Leave it empty for an account that collects what something costs, such as "Repairs". For a [loan](doc:contracts#loans), it is set by itself: the money you owe.
- *IBAN* is the one of your bank account. The [statements of the bank](doc:statements) find their account by it.
- *Holders* are the persons the account belongs to.

In the tree, the currency after the name shows that a dossier has an account.

## The payments of a dossier

Select a dossier with an account, and you see its *Payments*, the last one first. *Documents* above the list shows the documents. The
balance in each line is that of the account after the payment, also if you filter the list or sort it differently. *Other accounts* are the other side of the payment; click one to go there.

A double-click on a payment opens it. So does the arrow at the end of its row. On a phone, tap it. With *Edit* you correct the values.

If [statements of a bank](doc:statements) are booked, the opening balance is there, too, and in red what is missing.

## Entering a payment

1. Select the dossier and press *Enter payment*.
2. Choose *Spent* or *Received* and enter the *Amount*, always without a sign.
3. *Bank account or cash* says where the money comes from or where it goes. *What for* is the account the payment is for. If you do not
   know it yet, leave it empty.
4. Choose the *Invoice* if you have it. The list offers the documents of the dossiers you chose and those added within the last twelve
   months.
5. Press *Enter*.

## Open payments

A payment is *Open* as long as a part of it is not assigned. The list of the bank account marks it. The
open payments of all accounts of an area are in the [open items](doc:open-items).

Select one or several payments, press *Assign to an account* and choose the account. With the mouse, drag them onto the dossier in the
tree instead. *Remove assignment* makes them open again. If the list has no account that fits, create a dossier [with an
account](#giving-a-dossier-an-account) first, such as "Groceries".

On the page of the account a payment is assigned to, both commands change only the part that is on it. On the page of the bank account,
they change the whole payment. If it is split, you are asked first.

## Assigning payments by themselves

A payment belongs to the dossier whose [marks](doc:dossiers#marks) fit it. If that is exactly one with an account, it is booked there. If
none fits, or several do, it stays open, and [you decide](doc:open-items#payment-without-assignment).

The dossier can learn the mark from a payment: when you assign one, Scriniarius asks in the same dialog whether such payments always belong to this
account. With *Yes, always* you see how many other open payments that fits. They are assigned at once, and new ones by themselves later.

- *Known by* is there for a debit. The *Mandate ID* stands for one contract, also if the payee has several with you, such as for three mobile
  phones. With a payment by card in a shop, each purchase has one of its own: then take the payee.
- *Name contains* is the part of the payee that matters. It has to occur as whole words, in capitals or not.
- Without the check mark nothing is remembered, and the question comes again the next time.
- What is remembered is a mark of the dossier. Documents of this correspondent or with this mandate ID are filed there, too. To
  end it, remove the mark with *Edit dossier*. Payments that are assigned stay where they are.

## Only payments with a certain purpose

Your employer pays the salary, and refunds expenses. For that, a mark also has *Purpose contains* and *Purpose does not contain*, in the
dialog after *Yes, always* and with *Edit dossier*. For the salary, enter "Expenses" as what the purpose does not contain, or "Salary" as
what it contains. The dialog tells how many open payments then fit.

- It is enough if the text occurs somewhere in the purpose, in capitals or not.
- The text may be a regular expression: "Salary|Bonus" fits both words, "Salary \d\d/\d{4}" only a salary with its month.
- Both are for payments only. Documents of the correspondent are filed in the dossier whatever they say here.
- What must not occur is not enough alone: a mark also needs a correspondent, a number, or what the purpose contains.

## Marks you enter yourself

Marks you enter yourself work the same way: a correspondent fits the payee, a number the purpose and the references of the bank. If several
accounts fit, [you decide](doc:open-items#payment-without-assignment).

The payment tells why it is there, such as *Automatically assigned: Groceries, because of Example Market*. If that is wrong, assign it to another
account or remove the assignment. What you have decided, Scriniarius does not change again.

If a payment comes regularly, such as for electricity or an insurance, create a [contract](doc:contracts). It assigns the payments and says
which one did not come.

## Splitting a payment

One payment is often for several things: 50 € of the 80 € for the repairs, 30 € for the garden chair.

1. Select the payment and press *Split*. The first row holds the whole amount.
2. Enter the amount of the first account and leave the field. *Left to assign* shows what is missing.
3. Press *Row*. The new row holds what is left. Choose its account.
4. Press *Apply*. This is possible only when nothing is left.

On "Repairs", the payment now shows 50.00, *of 80.00*. On the bank account it stays one line.

*Split* changes the parts later, too. Remove rows until one is left, and the payment is not split any more.

If you change the amount of a split payment, its parts stay as they are. The difference is open until you split it again.

## The invoice

When a payment is booked on the account of a [dossier](doc:dossiers), Scriniarius looks in this dossier for its invoice, whichever of the two came
first, and whether you have assigned the payment or a mark has. It does not look in other dossiers.

- **By the number of the invoice:** the invoice is the document whose *Invoice number* is in the purpose.
- **By the mandate ID and the day:** if a letter announces a debit without the number of an invoice, it has to state the mandate ID of the debit, and the
  day has to be the one of *Due*.
- **Only if there is no doubt:** if two documents fit, or if there are two debits with this mandate ID on that day, nothing is linked. Then choose the
  invoice with *Edit* at the payment.

The amount does not decide which invoice it is. It only says whether that is paid completely.

- **Discount:** if the invoice grants a discount and the payment is in time, the reduced amount counts as paid completely.
- **Part payments:** an invoice can have several payments. The document says what is still open or was too much. If you need not
  pay the rest, choose *Mark as paid*.
- **Another dossier:** if you move the invoice, the payment goes along. If you take it out of the dossier, the payment is open again and keeps
  its invoice.
- **Money you receive** is linked by itself only with a credit, which then says *Refunded on*.

An opened payment links to its *Invoice*, and the document shows with *Paid by* the payments it belongs to. If you choose the
invoice of an open payment yourself, the payment is booked on the account of the dossier the invoice is in. What may be missing for that is described in
[Open items](doc:open-items#no-account-for-the-invoice).

### Is the invoice paid?

The document says so with *Paid*, and the lists in the column *Paid*: *Open*, *Rest open* with the amount, *Paid on* with the day, or *Will be
debited*. It follows from the payments.

If the payment is not in Scriniarius, for example since somebody else has paid, choose *Mark as paid* in the menu *More* of the document.
*Not paid after all* takes that back, and also a rest you have waived.

## Cash

Cash is an account like any other. Create a dossier "Cash" with an account, without *Has a balance*. Assign the withdrawals at the cash
machine to it, with *always* if you like: a part of the name such as "cash machine" will do.

If you have paid an invoice in cash, choose *Paid in cash* in the menu *More* of the document. *Date* and *Amount* are filled in. *From account* is the
one you paid from in cash last. The first time, choose it yourself, or create it at once with *Create a new account for it*.

The payment is booked from the cash to the account of the dossier the invoice is in. What is left on "Cash" you have spent on something else, or
it is still in your purse.

- **Paid less:** the rest of the invoice stays open, unless it is the discount and you were in time.
- **Not paid in cash after all:** delete the payment. The amount is on "Cash" again, and the invoice is open.
- **The invoice is on a statement, too:** if the payment there names its number, the document says how much is too much. If
  the cash payment was a mistake, delete it.

## A payment in further dossiers

A payment can also be in a dossier without being booked there, such as the tax year. Drag it onto a dossier that has no account,
or choose *Further dossiers* with *Edit*. The dossier lists it with its whole amount, and one without an account
adds up each year. The payment stays booked where it was.

## Dividing an account

If "Repairs" gets too long, create the sub-dossiers "Roof" and "Heating" with an account each. Select the payments in "Repairs" and assign
them to one of the two. Their invoices stay linked.

## What a dossier has cost

A dossier with accounts below it, such as "House", has an *Evaluation*: a line for each dossier directly below, with everything it contains, and a
column for each year. If the dossier has an account itself, you find the evaluation beside its *Payments*; what is booked in it directly has a line of
its own.

A click on a number shows the payments it consists of, and from there each payment. On a phone, choose the year and tap a line.

- **Each payment counts once,** also if it is in several dossiers or its invoice is. It counts where it is booked. If it is only in a dossier, it
  counts there with its whole amount.
- **Expenses and income** are both shown without a sign and have a sum each. A refund reduces the expenses.
- **Balance at the end of the year** is what bank accounts, [loans](doc:contracts#loans) and [securities](doc:portfolio) have or owe. It is no expense and in no
  sum. If the price of a security is not known, the amount is empty and a note says why.
- **Loans:** the instalments are no expense, the interest is. What the bank has not stated yet is calculated, and the note says so.
- **Unexplained,** in red, is what is missing on a bank account because a statement is missing. It is in no sum. Upload the
  [statement](doc:statements), and it is gone.
- **The current year** says until which day something is known. Payments that are only expected do not count.

A dossier with no accounts below shows the payments that are in it, or whose invoice is, with the sum of each year.

You can also ask the assistant Albert: "What did we pay for electricity in 2025?"

## Deleting

*Delete payment* in the menu *More* of an open payment deletes it on all its accounts. You are asked first; it cannot be restored.

To take the account from a dossier, clear *With account*. Before, you see how many payments are open afterwards. The payments stay on
their other accounts. The same happens when you [delete the dossier](doc:dossiers#deleting-a-dossier).
