/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

/**
 * Stands between the application and a mail server, and makes that server less capable, encrypted,
 * silent or unreliable. Remembers what the application has said.
 */
@SuppressWarnings("javadoc")
public final class ImapProxy implements AutoCloseable {

	private static final Pattern CAPABILITIES = Pattern.compile("(?i)^\\* CAPABILITY .*|.*\\[CAPABILITY .*");

	private final int _serverPort;

	private final ServerSocket _listener;

	private final Set<Socket> _sockets = ConcurrentHashMap.newKeySet();

	private final List<String> _said = new CopyOnWriteArrayList<>();

	private volatile Set<String> _hidden = Set.of();

	private volatile boolean _silent;

	private volatile Pattern _cutBefore;

	private volatile Pattern _cutAfter;

	private volatile SSLContext _tls;

	private volatile SSLContext _startTls;

	/** Forwards to the given port of this machine. */
	public ImapProxy(int serverPort) throws IOException {
		_serverPort = serverPort;
		_listener = new ServerSocket(0, 50, InetAddress.getByName("localhost"));
		start(this::accept);
	}

	public int getPort() {
		return _listener.getLocalPort();
	}

	/** Does not mention these capabilities of the server. */
	public ImapProxy hide(String... capabilities) {
		_hidden = Set.of(capabilities);
		return this;
	}

	/** Accepts connections and says nothing. */
	public ImapProxy silent(boolean silent) {
		_silent = silent;
		return this;
	}

	/** Ends the connection instead of passing on such a command, <code>null</code> to pass on all. */
	public ImapProxy cutBefore(String command) {
		_cutBefore = command == null ? null : Pattern.compile(command);
		return this;
	}

	/** Passes such a command on, and ends the connection before the answer arrives. */
	public ImapProxy cutAfter(String command) {
		_cutAfter = command == null ? null : Pattern.compile(command);
		return this;
	}

	/** Encrypts from the start. */
	public ImapProxy tls(SSLContext context) {
		_tls = context;
		return this;
	}

	/** Offers STARTTLS. */
	public ImapProxy startTls(SSLContext context) {
		_startTls = context;
		return this;
	}

	/** Forgets what was said. */
	public void forget() {
		_said.clear();
	}

	/** The commands of all connections, without the tag in front. */
	public List<String> said() {
		return List.copyOf(_said);
	}

	/** The number of connections that are open. */
	public int connections() {
		return _sockets.size();
	}

	@Override
	public void close() throws IOException {
		_listener.close();
		for (Socket socket : _sockets) {
			socket.close();
		}
	}

	private interface Work {
		void run() throws IOException;
	}

	private static void start(Work work) {
		Thread thread = new Thread(() -> {
			try {
				work.run();
			} catch (IOException ex) {
				// The connection is closed.
			}
		}, "imap-proxy");
		thread.setDaemon(true);
		thread.start();
	}

	private void accept() throws IOException {
		while (true) {
			Socket client = _listener.accept();
			_sockets.add(client);
			start(() -> {
				try {
					serve(client);
				} finally {
					_sockets.remove(client);
					client.close();
				}
			});
		}
	}

	private void serve(Socket plainClient) throws IOException {
		if (_silent) {
			while (plainClient.getInputStream().read() >= 0) {
				// Say nothing.
			}
			return;
		}
		Socket client = _tls == null ? plainClient : encrypted(plainClient, _tls);
		boolean offerStartTls = _startTls != null;
		try (Socket server = new Socket(InetAddress.getLoopbackAddress(), _serverPort)) {
			InputStream fromServer = new BufferedInputStream(server.getInputStream());
			InputStream fromClient = new BufferedInputStream(client.getInputStream());
			OutputStream toClient = client.getOutputStream();
			if (offerStartTls) {
				// Up to STARTTLS, one answer follows each command.
				toClient.write(answer(readLine(fromServer), true));
				while (true) {
					String command = readLine(fromClient);
					if (command == null) {
						return;
					}
					_said.add(withoutTag(command));
					String tag = command.substring(0, command.indexOf(' '));
					if (withoutTag(command).equalsIgnoreCase("STARTTLS")) {
						toClient.write((tag + " OK Begin TLS\r\n").getBytes(StandardCharsets.ISO_8859_1));
						toClient.flush();
						break;
					}
					server.getOutputStream().write(command.getBytes(StandardCharsets.ISO_8859_1));
					String line;
					do {
						line = readLine(fromServer);
						if (line == null) {
							return;
						}
						toClient.write(answer(line, true));
					} while (!line.startsWith(tag + " "));
					toClient.flush();
				}
				client = encrypted(plainClient, _startTls);
				fromClient = new BufferedInputStream(client.getInputStream());
				toClient = client.getOutputStream();
			}
			OutputStream answers = toClient;
			start(() -> {
				try {
					String line;
					while ((line = readLine(fromServer)) != null) {
						answers.write(answer(line, false));
						if (fromServer.available() == 0) {
							answers.flush();
						}
					}
				} finally {
					plainClient.close();
				}
			});
			String command;
			while ((command = readLine(fromClient)) != null) {
				_said.add(withoutTag(command));
				if (matches(_cutBefore, command)) {
					return;
				}
				boolean last = matches(_cutAfter, command);
				if (last) {
					// What the server says to it gets nowhere.
					plainClient.close();
				}
				server.getOutputStream().write(command.getBytes(StandardCharsets.ISO_8859_1));
				server.getOutputStream().flush();
				if (last) {
					try {
						Thread.sleep(500);
					} catch (InterruptedException ex) {
						return;
					}
					return;
				}
			}
		}
	}

	private static boolean matches(Pattern pattern, String command) {
		return pattern != null && pattern.matcher(command).find();
	}

	private static String withoutTag(String command) {
		return command.strip().replaceFirst("^[A-Z]+\\d+ ", "");
	}

	private byte[] answer(String line, boolean offerStartTls) {
		if (line == null) {
			return new byte[0];
		}
		String result = line;
		if (CAPABILITIES.matcher(line.strip()).matches()) {
			for (String capability : _hidden) {
				result = result.replaceAll("(?i) " + Pattern.quote(capability) + "(?=[ \\]\r])", "");
			}
			// Of the server behind this.
			result = result.replaceAll("(?i) STARTTLS(?=[ \\]\r])", "");
			if (offerStartTls) {
				result = result.replaceFirst("(?i)CAPABILITY IMAP4rev1", "CAPABILITY IMAP4rev1 STARTTLS");
			}
		}
		return result.getBytes(StandardCharsets.ISO_8859_1);
	}

	private static SSLSocket encrypted(Socket socket, SSLContext context) throws IOException {
		SSLSocket result = (SSLSocket) context.getSocketFactory().createSocket(socket, null, socket.getPort(), true);
		result.setUseClientMode(false);
		return result;
	}

	/** With the line end, <code>null</code> at the end of the connection. */
	private static String readLine(InputStream in) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		int c;
		while ((c = in.read()) >= 0) {
			result.write(c);
			if (c == '\n') {
				break;
			}
		}
		return result.size() == 0 ? null : result.toString(StandardCharsets.ISO_8859_1);
	}

}
