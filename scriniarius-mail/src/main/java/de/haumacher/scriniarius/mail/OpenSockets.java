/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.SocketFactory;

/**
 * Makes the sockets of one connection, so that another thread can end it at any time: a closed socket
 * ends whatever waits for it. The thread itself must not be interrupted, since an interrupt closes the
 * files an embedded database has open.
 */
final class OpenSockets extends SocketFactory {

	private final Set<Socket> _sockets = ConcurrentHashMap.newKeySet();

	private volatile boolean _closed;

	/** Closes all sockets; no further one is made. */
	void close() {
		_closed = true;
		for (Socket socket : _sockets) {
			try {
				socket.close();
			} catch (IOException ex) {
				// It is of no use any more.
			}
		}
	}

	@Override
	public Socket createSocket() throws IOException {
		Socket result = new Socket();
		_sockets.add(result);
		if (_closed) {
			result.close();
		}
		return result;
	}

	@Override
	public Socket createSocket(String host, int port) throws IOException {
		return connected(new InetSocketAddress(host, port), null);
	}

	@Override
	public Socket createSocket(InetAddress host, int port) throws IOException {
		return connected(new InetSocketAddress(host, port), null);
	}

	@Override
	public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
		return connected(new InetSocketAddress(host, port), new InetSocketAddress(localHost, localPort));
	}

	@Override
	public Socket createSocket(InetAddress host, int port, InetAddress localHost, int localPort) throws IOException {
		return connected(new InetSocketAddress(host, port), new InetSocketAddress(localHost, localPort));
	}

	private Socket connected(InetSocketAddress address, InetSocketAddress local) throws IOException {
		Socket result = createSocket();
		if (local != null) {
			result.bind(local);
		}
		result.connect(address);
		return result;
	}

}
