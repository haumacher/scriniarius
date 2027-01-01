---
description: The assistant Albert - what you can ask, which documents it sees, correcting a parser, and what it does only with your consent.
order: 100
---

# Albert

Albert is an assistant that answers questions about your documents. The button at the bottom right opens it over any page, and
closes it again.

## Asking

Write as you would to a person and press Enter:

- "When can I cancel this?" with a contract selected
- "What did we pay for electricity last year?"
- "Which invoices are not paid yet?"
- "Which insurance policies expire next year?"

Albert is told what you have open: the selected document, or else the selected dossier, correspondent, tag or scanner. If
nothing is selected, it is the [area](doc:areas). If you select another document, your next question is about that one.
On the pages *Correspondents* and *Tags*, open the document first.
Several selected documents are not told: name in your question which ones you mean.

The conversation goes on when you change the page or close Albert. Start another one with *New chat*. Earlier ones are under
*Chats*. Other users do not see your chats.

Albert can be wrong. Check in the document what matters.

## What Albert sees

Albert sees what you have access to, in all your areas, and nothing else. What you have open is only a hint.

## What Albert changes

Albert can also change something for you, for example "Put these three invoices into the dossier Taxes / 2026" or
"I paid this invoice in cash". It shows you what it is about to do and waits for your consent, as long as the switch *Auto-approve* below the text is off.

## Writing a letter

Select a contract, for example, and write "Write a cancellation for this contract". Albert takes the recipient, the address and the
contract number from the document, and says what is missing. If it does not know your own address, it asks for it, and remembers it
for the next letter only if you agree.

The letter appears beside the chat. You can edit and download it there, for example as a PDF, or tell Albert what to change. Albert
does not send it. On request ("Put the letter into the archive"), it stores the letter as a PDF in the dossiers of the contract, once you
agree.

Read the letter before you send it. For a cancellation, check the notice period and the required form in the contract: Albert gives
no legal advice.

## Correcting a parser

If a [parser the language model has written](doc:admin/documents/parsers) has read a value of a document of a bank wrongly, open the document and say so: "The day of
payment is wrong, correct it". Albert looks for the right place in the document, tries it with this and other documents of the parser, and tells you
what would change. Once you agree, it saves the corrected parser.

It is not in use yet then: an administrator has to release it, which Albert does not do for them. After the release, texts and days change
by themselves, except for what somebody has changed by hand. Where an amount or an account is another one, you are [asked](doc:open-items#document-read-differently) before anything is booked again. Albert only tells you about documents you have access to; what becomes of all others, the administrator sees before the release. You need the right to change the document. Parsers that belong to the application cannot be corrected.

## Using another assistant

An assistant on your computer, such as Claude Code, can work with your documents too:

1. Open the menu with your name at the top right, then *Settings*, and there *Connected applications*.
2. Press *Connect an assistant* and choose what it may do. With *Read only*, it answers questions. With *Read and change*, it can
   also add and file documents.
3. Press *Connect*, copy the command shown and run it on your computer. It is shown only this one time.

The command contains an access token, which works like a password: do not pass it on. To disconnect the assistant, select its entry
in the same list and press *Revoke*.
