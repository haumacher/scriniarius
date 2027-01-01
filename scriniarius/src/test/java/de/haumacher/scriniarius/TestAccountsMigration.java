/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import static de.haumacher.scriniarius.TestKindsMigration.*;

import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.sql.PooledConnection;

/**
 * The migrations that create accounts and payments ({@code Accounts_and_payments.migration.xml}), what the documents
 * of a bank state ({@code Bank_documents.migration.xml}, {@code Reading_bank_documents.migration.xml}) and how payments find
 * their account ({@code Marks_of_payments.migration.xml}) and their invoice ({@code Invoices_and_payments.migration.xml}), contracts, and what letters say about them: they make of the former model the one a new installation has, and a
 * repetition changes nothing.
 */
public class TestAccountsMigration extends BasicTestCase {

	private static final String TYPES = "Account|AccountLine|Payment|Posting|PaymentState|PostingSource|BankDocument|UndecidedLine|BankDocumentKind|BankDocumentState|Dossier|Document|PaymentMethod|Contract|ContractStep|PaymentInterval|LetterState|Mark|Portfolio|StatedPosition|HoldingChange|BankFormState"
		+ "|AccountStatement|SecuritiesDocument|PortfolioStatement|DocumentLine|StatementLine|SettledUnits|Settlement|SettlementExecution|SettlementCharge|SettlementKind|ChargeKind";

	private static final String FORMER = """
		<delete-reference name="scriniarius:SecuritiesDocument#settlements"/>
		<delete-reference name="scriniarius:SecuritiesDocument#undecidedLines"/>
		<delete-reference name="scriniarius:SecuritiesDocument#portfolio"/>
		<delete-reference name="scriniarius:PortfolioStatement#positions"/>
		<delete-reference name="scriniarius:AccountStatement#lines"/>
		<delete-reference name="scriniarius:AccountStatement#account"/>
		<delete-reference name="scriniarius:DocumentLine#candidates"/>
		<delete-reference name="scriniarius:Settlement#executions"/>
		<delete-reference name="scriniarius:Settlement#charges"/>
		<delete-reference name="scriniarius:Settlement#kind"/>
		<delete-reference name="scriniarius:SettlementCharge#kind"/>
		<delete-reference name="scriniarius:BankDocument#formState"/>
		<delete-class name="scriniarius:PortfolioStatement"/>
		<delete-class name="scriniarius:SecuritiesDocument"/>
		<delete-class name="scriniarius:AccountStatement"/>
		<delete-class name="scriniarius:SettlementCharge"/>
		<delete-class name="scriniarius:SettlementExecution"/>
		<delete-class name="scriniarius:Settlement"/>
		<delete-class name="scriniarius:SettledUnits"/>
		<delete-class name="scriniarius:StatementLine"/>
		<delete-enumeration name="scriniarius:BankFormState"/>
		<delete-enumeration name="scriniarius:SettlementKind"/>
		<delete-enumeration name="scriniarius:ChargeKind"/>
		<delete-property name="scriniarius:Mark#purpose"/>
		<delete-property name="scriniarius:Mark#notPurpose"/>
		<delete-reference name="scriniarius:Dossier#portfolio"/>
		<delete-class name="scriniarius:Portfolio"/>
		<delete-reference name="scriniarius:BankDocument#portfolio"/>
		<delete-property name="scriniarius:BankDocument#settlementAccount"/>
		<delete-reference name="scriniarius:BankDocument#positions"/>
		<delete-class name="scriniarius:StatedPosition"/>
		<delete-property name="scriniarius:Posting#quantity"/>
		<delete-property name="scriniarius:Posting#price"/>
		<delete-property name="scriniarius:Posting#tradingVenue"/>
		<delete-property name="scriniarius:Posting#statedGain"/>
		<delete-reference name="scriniarius:Posting#security"/>
		<delete-reference name="scriniarius:Posting#movement"/>
		<delete-property name="scriniarius:Account#isin"/>
		<delete-property name="scriniarius:Account#wkn"/>
		<delete-property name="scriniarius:Document#invoiceTotal"/>
		<delete-property name="scriniarius:Document#invoiceNumber"/>
		<delete-property name="scriniarius:Document#discountPercent"/>
		<delete-property name="scriniarius:Document#discountUntil"/>
		<delete-reference name="scriniarius:Dossier#contract"/>
		<delete-reference name="scriniarius:Contract#steps"/>
		<delete-class name="scriniarius:ContractStep"/>
		<delete-class name="scriniarius:Contract"/>
		<delete-reference name="scriniarius:Document#paymentInterval"/>
		<delete-reference name="scriniarius:Document#contractLetter"/>
		<delete-reference name="scriniarius:Document#advancePayments"/>
		<delete-property name="scriniarius:Document#contractNumber"/>
		<delete-property name="scriniarius:Document#regularAmount"/>
		<delete-property name="scriniarius:Document#validFrom"/>
		<delete-property name="scriniarius:Document#contractEnd"/>
		<delete-property name="scriniarius:Document#loanInterest"/>
		<delete-property name="scriniarius:Document#remainingDebt"/>
		<delete-reference name="scriniarius:Document#loanStatement"/>
		<delete-property name="scriniarius:Document#credit"/>
		<delete-enumeration name="scriniarius:LetterState"/>
		<delete-enumeration name="scriniarius:PaymentInterval"/>
		<delete-property name="scriniarius:Document#paymentStatus"/>
		<delete-property name="scriniarius:Document#markedPaid"/>
		<delete-property name="scriniarius:Document#waived"/>
		<delete-reference name="scriniarius:Document#paymentMethod"/>
		<delete-enumeration name="scriniarius:PaymentMethod"/>
		<delete-reference name="scriniarius:Payment#notInvoices"/>
		<delete-reference name="scriniarius:Payment#onlyOnce"/>
		<delete-class name="scriniarius:AccountLine"/>
		<delete-reference name="scriniarius:Document#bankDocument"/>
		<delete-reference name="scriniarius:Payment#formerSources"/>
		<delete-reference name="scriniarius:Posting#sources"/>
		<delete-reference name="scriniarius:BankDocument#undecidedLines"/>
		<delete-class name="scriniarius:UndecidedLine"/>
		<delete-class name="scriniarius:DocumentLine"/>
		<delete-class name="scriniarius:BankDocument"/>
		<delete-class name="scriniarius:PostingSource"/>
		<delete-enumeration name="scriniarius:BankDocumentKind"/>
		<delete-enumeration name="scriniarius:BankDocumentState"/>
		<delete-reference name="scriniarius:Dossier#account"/>
		<delete-reference name="scriniarius:Payment#postings"/>
		<delete-reference name="scriniarius:Posting#account"/>
		<delete-class name="scriniarius:Posting"/>
		<delete-class name="scriniarius:Payment"/>
		<delete-class name="scriniarius:Account"/>
		<delete-enumeration name="scriniarius:HoldingChange"/>
		<delete-enumeration name="scriniarius:PaymentState"/>
		<add-annotations name="scriniarius:Document">
			<annotations>
				<lifecycle-handlers>
					<handler class="de.haumacher.scriniarius.area.AreaKeeper"/>
				</lifecycle-handlers>
			</annotations>
		</add-annotations>
		<add-annotations name="scriniarius:Document#area">
			<annotations>
				<change-handlers>
					<handler class="de.haumacher.scriniarius.area.AreaKeeper"/>
				</change-handlers>
			</annotations>
		</add-annotations>
		<add-annotations name="scriniarius:Document#dossiers">
			<annotations>
				<change-handlers>
					<handler changed="document -> attribute -> before -> now -> null" without-security="true"/>
				</change-handlers>
			</annotations>
		</add-annotations>""";

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		FilingFixture.clearArchive();
	}

	/** The model of the migration is that of a new installation. */
	public void testFormerDatabase() throws Exception {
		inFormer(connection -> {
			migrate(connection);
			List<String> model = model(connection, TYPES);
			assertEquals(33, model.size());

			TestKindsMigration.run(connection, processors(FORMER));
			assertEquals(3, model(connection, TYPES).size());

			for (int time = 0; time < 2; time++) {
				migrate(connection);
				assertEquals("The upgrade of the model finds no difference.", String.join("\n", model), String.join("\n", model(connection, TYPES)));
			}
		});
	}

	private static void migrate(PooledConnection connection) {
		for (String name : List.of("Accounts_and_payments", "Bank_documents", "Reading_bank_documents", "Marks_of_payments", "Invoices_and_payments", "Contracts", "Contracts_and_payments",
			"Contracts_from_documents", "Loans", "Portfolios", "Taxes_and_orders", "Marks_by_purpose", "Forms_of_bank_documents", "Kept_documents", "Filled_forms")) {
			TestKindsMigration.run(connection, migration(name).getProcessors());
		}
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestAccountsMigration.class);
	}

}
