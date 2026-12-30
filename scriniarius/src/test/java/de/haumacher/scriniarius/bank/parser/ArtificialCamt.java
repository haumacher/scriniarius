/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * An artificial message with the lines of an invented account in the format CAMT, as {@link CamtReader} reads it. It is
 * valid by the schema of its version.
 *
 * @param type
 *        <code>052</code> for a report, <code>053</code> for a statement.
 * @param version
 *        2 or 8, between which the elements differ.
 * @param createdAt
 *        The time the message was made.
 * @param account
 *        What identifies the account, see {@link #iban(String)}.
 * @param period
 *        The first and the last time covered, empty if they are not stated.
 * @param page
 *        The number of the message among those that belong together, 0 for none.
 */
public record ArtificialCamt(String type, int version, String createdAt, String account, String bank, List<String> period, int page,
		List<Balance> balances, List<Entry> entries) {

	/** The invented account all messages are about, if nothing else is said. */
	public static final String IBAN = "DE73900000172233445566";

	/** A balance, below zero for a debt. */
	public record Balance(String code, String day, String amount) {
		// Pure data.
	}

	/** One of the two sides of a transaction; what is <code>null</code> is left out. */
	public record Party(String name, String iban, String bic) {
		// Pure data.
	}

	/**
	 * A transaction within an entry.
	 *
	 * @param amount
	 *        <code>null</code> to leave it out.
	 * @param more
	 *        Further elements behind the remittance information.
	 */
	public record Detail(String endToEndId, String mandate, String creditorId, String amount, String original, Party debtor, Party creditor,
			String purpose, String more) {

		/** With what was paid in another currency: amount, currency and rate. */
		public Detail inCurrency(String value, String currency, String rate) {
			return new Detail(endToEndId, mandate, creditorId, amount, value + " " + currency + " " + rate, debtor, creditor, purpose, more);
		}

		/** As part of a collection. */
		public Detail of(String part) {
			return new Detail(endToEndId, mandate, creditorId, part, original, debtor, creditor, purpose, more);
		}

		/** Money that comes back; the sides stay those of the first payment. */
		public Detail returned(String reason) {
			return new Detail(endToEndId, mandate, creditorId, amount, original, debtor, creditor, purpose,
				"<RtrInf><Rsn><Cd>AC04</Cd></Rsn><AddtlInf>" + reason + "</AddtlInf></RtrInf>");
		}
	}

	/** An entry, with an amount below zero for money spent. */
	public record Entry(String amount, String currency, String state, String booked, String value, String text, List<Detail> details) {

		public Entry(String amount, String day, String text, Detail... details) {
			this(amount, "EUR", "BOOK", day, day, text, List.of(details));
		}

		/** Another state than booked. */
		public Entry in(String other) {
			return new Entry(amount, currency, other, booked, value, text, details);
		}

		/** An amount in another currency. */
		public Entry of(String other) {
			return new Entry(amount, other, state, booked, value, text, details);
		}
	}

	/** A payment to somebody, or from somebody if the amount is above zero. */
	public static Entry payment(String amount, String day, String text, String name, String purpose) {
		return new Entry(amount, day, text, detail(amount, name, null, purpose));
	}

	/** The transaction of such a payment. */
	public static Detail detail(String amount, String name, String iban, String purpose) {
		Party own = new Party("Erika Beispiel", null, null);
		Party other = new Party(name, iban, iban == null ? null : "TESTDE00XXX");
		boolean isSpent = amount.startsWith("-");
		return new Detail("NOTPROVIDED", null, null, null, null, isSpent ? own : other, isSpent ? other : own, purpose, "");
	}

	/** A statement or report without balances and lines. */
	public static ArtificialCamt message(String type, int version, String createdAt) {
		return new ArtificialCamt(type, version, createdAt, iban(IBAN), "Testbank", List.of(), 0, List.of(), List.of());
	}

	/** The identification of an account by its IBAN. */
	public static String iban(String iban) {
		return "<IBAN>" + iban + "</IBAN>";
	}

	public ArtificialCamt with(Entry... others) {
		return new ArtificialCamt(type, version, createdAt, account, bank, period, page, balances, List.of(others));
	}

	public ArtificialCamt with(List<Entry> others) {
		return with(others.toArray(Entry[]::new));
	}

	public ArtificialCamt withVersion(int other) {
		return new ArtificialCamt(type, other, createdAt, account, bank, period, page, balances, entries);
	}

	public ArtificialCamt withAccount(String other) {
		return new ArtificialCamt(type, version, createdAt, other, bank, period, page, balances, entries);
	}

	public ArtificialCamt withBank(String other) {
		return new ArtificialCamt(type, version, createdAt, account, other, period, page, balances, entries);
	}

	public ArtificialCamt withPeriod(String from, String to) {
		return new ArtificialCamt(type, version, createdAt, account, bank, List.of(from, to), page, balances, entries);
	}

	public ArtificialCamt withPage(int number) {
		return new ArtificialCamt(type, version, createdAt, account, bank, period, number, balances, entries);
	}

	/** With one balance more. */
	public ArtificialCamt withBalance(String code, String day, String amount) {
		List<Balance> all = new ArrayList<>(balances);
		all.add(new Balance(code, day, amount));
		return new ArtificialCamt(type, version, createdAt, account, bank, period, page, all, entries);
	}

	/** The XML document. */
	public String toXml() {
		boolean isStatement = type.equals("053");
		String body = isStatement ? "BkToCstmrStmt" : "BkToCstmrAcctRpt";
		String part = isStatement ? "Stmt" : "Rpt";
		StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.")
			.append(type).append(".001.0").append(version).append("\">\n<").append(body).append("><GrpHdr><MsgId>M1</MsgId><CreDtTm>").append(createdAt)
			.append("</CreDtTm>");
		if (page > 0 && !isNew()) {
			out.append(pagination("MsgPgntn"));
		}
		out.append("</GrpHdr>\n<").append(part).append("><Id>1</Id>");
		if (page > 0 && isNew()) {
			out.append(pagination(part + "Pgntn"));
		}
		out.append("<CreDtTm>").append(createdAt).append("</CreDtTm>");
		if (!period.isEmpty()) {
			out.append("<FrToDt><FrDtTm>").append(period.get(0)).append("</FrDtTm><ToDtTm>").append(period.get(1)).append("</ToDtTm></FrToDt>");
		}
		out.append("\n<Acct><Id>").append(account).append("</Id><Ccy>EUR</Ccy><Ownr><Nm>Erika Beispiel</Nm></Ownr><Svcr><FinInstnId>").append(bic("TESTDE00XXX"))
			.append(element("Nm", bank)).append("</FinInstnId></Svcr></Acct>\n");
		for (Balance balance : balances) {
			out.append("<Bal><Tp><CdOrPrtry><Cd>").append(balance.code()).append("</Cd></CdOrPrtry></Tp>").append(amount(balance.amount(), "EUR"))
				.append("<Dt><Dt>").append(balance.day()).append("</Dt></Dt></Bal>\n");
		}
		entries.forEach(entry -> append(out, entry));
		return out.append("</").append(part).append("></").append(body).append("></Document>\n").toString();
	}

	private boolean isNew() {
		return version >= 8;
	}

	private String pagination(String name) {
		return "<" + name + "><PgNb>" + page + "</PgNb><LastPgInd>false</LastPgInd></" + name + ">";
	}

	private void append(StringBuilder out, Entry entry) {
		out.append("<Ntry>").append(amount(entry.amount(), entry.currency())).append("<Sts>").append(isNew() ? element("Cd", entry.state()) : entry.state())
			.append("</Sts>");
		if (entry.booked() != null) {
			out.append("<BookgDt><Dt>").append(entry.booked()).append("</Dt></BookgDt>");
		}
		if (entry.value() != null) {
			out.append("<ValDt><Dt>").append(entry.value()).append("</Dt></ValDt>");
		}
		out.append("<AcctSvcrRef>NONREF</AcctSvcrRef><BkTxCd><Prtry><Cd>NMSC+000</Cd><Issr>DK</Issr></Prtry></BkTxCd>");
		if (!entry.details().isEmpty()) {
			out.append("\n<NtryDtls>");
			entry.details().forEach(detail -> append(out, entry, detail));
			out.append("</NtryDtls>");
		}
		out.append(element("AddtlNtryInf", entry.text())).append("</Ntry>\n");
	}

	private void append(StringBuilder out, Entry entry, Detail detail) {
		out.append("<TxDtls><Refs>").append(element("EndToEndId", detail.endToEndId())).append(element("MndtId", detail.mandate())).append("</Refs>");
		String amounts = "";
		if (detail.original() != null) {
			String[] original = detail.original().split(" ");
			amounts = "<InstdAmt><Amt Ccy=\"" + original[1] + "\">" + original[0] + "</Amt><CcyXchg><SrcCcy>" + original[1] + "</SrcCcy><TrgtCcy>EUR</TrgtCcy><XchgRate>"
				+ original[2] + "</XchgRate></CcyXchg></InstdAmt>";
		}
		if (detail.amount() != null) {
			if (isNew()) {
				out.append(amount((entry.amount().startsWith("-") ? "-" : "") + detail.amount(), "EUR"));
			} else {
				amounts += "<TxAmt><Amt Ccy=\"EUR\">" + detail.amount() + "</Amt></TxAmt>";
			}
		}
		if (isNew() && detail.amount() == null) {
			out.append(amount(entry.amount(), entry.currency()));
		}
		out.append(amounts.isEmpty() ? "" : element("AmtDtls", amounts, false));
		out.append("\n<RltdPties>").append(party("Dbtr", detail.debtor(), null)).append(party("Cdtr", detail.creditor(), detail.creditorId())).append("</RltdPties>");
		String agents = agent("Dbtr", detail.debtor()) + agent("Cdtr", detail.creditor());
		out.append(agents.isEmpty() ? "" : element("RltdAgts", agents, false));
		if (detail.purpose() != null) {
			// The bank cuts a text into pieces of 140 characters.
			out.append("<RmtInf>");
			for (String text : detail.purpose().split("\n")) {
				out.append(element("Ustrd", text));
			}
			out.append("</RmtInf>");
		}
		out.append(detail.more()).append("</TxDtls>");
	}

	private String party(String role, Party party, String id) {
		if (party == null) {
			return "";
		}
		String content = element("Nm", party.name()) + (id == null ? "" : "<Id><PrvtId><Othr><Id>" + id + "</Id></Othr></PrvtId></Id>");
		return element(role, isNew() ? element("Pty", content, false) : content, false)
			+ (party.iban() == null ? "" : element(role + "Acct", "<Id>" + iban(party.iban()) + "</Id>", false));
	}

	private String agent(String role, Party party) {
		return party == null || party.bic() == null ? "" : "<" + role + "Agt><FinInstnId>" + bic(party.bic()) + "</FinInstnId></" + role + "Agt>";
	}

	private String bic(String bic) {
		return element(isNew() ? "BICFI" : "BIC", bic);
	}

	private static String amount(String amount, String currency) {
		return "<Amt Ccy=\"" + currency + "\">" + amount.replace("-", "") + "</Amt><CdtDbtInd>" + (amount.startsWith("-") ? "DBIT" : "CRDT") + "</CdtDbtInd>";
	}

	private static String element(String name, String text) {
		return element(name, text, true);
	}

	private static String element(String name, String content, boolean isText) {
		return content == null ? "" : "<" + name + ">" + (isText ? content.replace("&", "&amp;").replace("<", "&lt;") : content) + "</" + name + ">";
	}

	public byte[] toBytes() {
		return toXml().getBytes(StandardCharsets.UTF_8);
	}

	/** A ZIP file with a file for each message, <code>1.xml</code>, <code>2.xml</code> and so on. */
	public static byte[] zip(ArtificialCamt... messages) {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(result)) {
			int n = 0;
			for (ArtificialCamt message : messages) {
				zip.putNextEntry(new ZipEntry(++n + ".xml"));
				zip.write(message.toBytes());
			}
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		return result.toByteArray();
	}

}
