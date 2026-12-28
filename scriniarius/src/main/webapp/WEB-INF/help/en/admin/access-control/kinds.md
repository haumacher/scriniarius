---
description: The page Kinds - the kinds of documents the filing chooses from, their explanations, names, icons and title patterns, and deleting a kind.
order: 22
---

# Kinds

Every document may have a kind, such as invoice, contract or official notice. On this page you decide which kinds there are. The list
holds for all [areas](doc:areas). Everybody sees the kinds, only administrators change them.

A new installation comes with a list of common kinds. Change it as you like.

## Creating a kind

1. Press *New kind* and enter a *Name*, in English, in German or in both. Everybody sees the name in their own language; if it is
   missing there, they see the other one.
2. Choose an *Icon*. It stands for the kind and for its documents. Without one, they show a plain sheet.
3. Enter an *Explanation*: what belongs to this kind.
4. If the documents of this kind are to be called alike, enter a [*Title pattern*](#the-title-pattern).
5. Press *Create*.

No two kinds may have the same name, not even in different languages.

## The explanation decides

When a document is [filed](doc:filing#what-happens-by-itself), the language model chooses its kind by the names and the explanations. If
none fits, the document has no kind; the language model never creates one.

- Name what belongs to the kind: *Confirms a payment, a purchase or a delivery: till receipt, delivery note, donation receipt.*
- If two kinds are close to each other, say what does **not** belong: *Not the insurance policy.*

A change counts for the documents read from then on. A document that is there already keeps its kind until you change it or choose
*Read again*.

## The title pattern

With a *Title pattern*, the application makes the [titles](doc:filing#the-title) of the documents of this kind. `{kind} {subject} {period} –
{correspondent}` gives `Invoice Web hosting 08/2026 – Example Hosting Ltd.`

| Placeholder | What it stands for |
|---|---|
| `{kind}` | the name of the kind |
| `{subject}` | the subject of the document |
| `{period}` | the period it covers |
| `{correspondent}` | the name of the correspondent |

- What a document does not have is left out together with the separator before it: `Invoice Washing machine – Example Ltd.`
- If the pattern asks for the subject and a document has none, the language model gives the title, as it does without a pattern.
- Everything else in the pattern is taken as it is.
- A change holds at once, for all documents of this kind. A title somebody has written stays.

## Deleting a kind

Press *Delete*. You are asked before and see how many documents have this kind. They stay, without a kind. A deleted kind cannot be
restored.
