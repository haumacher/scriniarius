---
description: The page Parsers - which documents of banks can be read, checking and releasing a parser the language model has written, writing it again, switching it off, new kinds of documents.
order: 20
---

# Parsers

A parser reads the [statements](doc:statements) of one bank without the language model. Some belong to the application. The language model writes
others when somebody [asks for one](doc:open-items#no-parser). Those are used for nothing until an administrator releases them here. The number at
the page says how many wait.

Select a parser to see its script and what it knows a document by. Those of the application cannot be changed. They come with a new version.
If one of them reads a document wrongly, [have one of your own written](#replacing-a-parser-of-the-application).

## Releasing a parser

The application has checked the parser already: the payments add up to the balances of the document, and nothing of the document is in the parser.
Whether the right words are in the right place is for you to see.

1. Select the parser. Below its state you see what it reads in the document it was written for.
2. Open the document at *Written for* and compare the period, the balances, and the payments with their signs.
3. Press *Release*.

From then on, the parser counts for all [areas](doc:areas). The documents that lack a parser are read again by themselves, and booked if it fits.

Administrators have access to all areas. When they release a parser, they therefore also see the document it was written for.

## Writing it again

If something is wrong, press *Write again* and say what: *The payee is in the second line.* The new parser waits for its release, too. If the former
one is in use, it stays so until then. Nobody can change a script by hand.

## Switching off and deleting

*Switch off* ends the use of a parser. What is booked stays. You can release it again. *Delete* removes it for good.

## Replacing a parser of the application

Open a document it reads wrongly, and choose *Have a parser written* in the menu *More*. Only administrators can do that. Once you release the new
parser here, it has priority over the one of the application. The document is read again, and with it those of the same form that are not booked
yet. What is booked stays.

If the checks of the one parser fail for a document and those of the other pass, the other one is used.

An update of Scriniarius may bring a parser for the same documents, too. The released one stays in use. Select it, and you see a note about the one
of the application. To use that one, switch the released one off.

## Release kind

You release a parser for the kind of document you have seen, such as the statements of an account. If it reads another kind later, such as
a settlement, or an export without balances with the first incoming payment, nothing is booked. The document is in the
[open items](doc:open-items#statement-not-booked), where only administrators find *Release kind*.

## If no parser comes

- **No language model:** set one up first. Until then, nobody can ask for a parser.
- **The document is too long:** the language model gets the beginning only. If even that is too much, have the parser written for a shorter statement
  of the same bank, and it reads the long one as well.
- **No parser passes the checks:** *Try again*, or use a stronger language model.
