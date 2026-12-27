/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import com.top_logic.basic.util.ResKey;
import com.top_logic.util.error.TopLogicException;

/**
 * The data of an invoice cannot be read, for the reason the message tells.
 */
public class InvoiceException extends TopLogicException {

	InvoiceException(ResKey reason) {
		super(reason);
	}

	InvoiceException(ResKey reason, Throwable cause) {
		super(reason, cause);
	}

}
