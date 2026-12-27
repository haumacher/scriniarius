/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.listener.Registration;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.channel.ChannelSink;
import com.top_logic.layout.view.channel.ChannelSource;

/**
 * Feeds a channel with a number that changes whenever the check of a mailbox begins or ends, so that a
 * page asks anew when a mailbox was last checked. That time is not stored, since every check would
 * otherwise be a change of the database.
 *
 * <pre>
 * &lt;source-channel name="checks"&gt;
 *   &lt;source class="de.haumacher.scriniarius.mail.MailboxChecksSource"/&gt;
 * &lt;/source-channel&gt;
 * </pre>
 */
@Label("Checks of mailboxes")
public class MailboxChecksSource implements ChannelSource {

	@Override
	public Registration subscribe(ViewContext context, ChannelSink sink) {
		Runnable listener = () -> sink.publish(Long.valueOf(MailboxService.changeCount()));
		MailboxService.addListener(listener);
		listener.run();
		return Registration.onDispose(() -> MailboxService.removeListener(listener));
	}

}
