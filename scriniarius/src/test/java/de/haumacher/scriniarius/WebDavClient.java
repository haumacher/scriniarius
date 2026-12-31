/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import junit.framework.Assert;

import com.top_logic.basic.thread.ThreadContextManager;

import de.haumacher.scriniarius.webdav.WebDavParentFilter;
import de.haumacher.scriniarius.webdav.WebDavServlet;

/**
 * Sends requests to the {@link WebDavServlet} as the programs of one account do.
 */
final class WebDavClient {

	/** The address of the top folder. */
	static final String BASE = "/scriniarius/dav";

	private final WebDavParentFilter _filter = new WebDavParentFilter();

	private final WebDavServlet _servlet = new WebDavServlet();

	private final String _login;

	WebDavClient(String login) {
		_login = login;
	}

	/** How the login name and a token are sent. */
	String credential(String token) {
		return Base64.getEncoder().encodeToString((_login + ":" + token).getBytes(StandardCharsets.UTF_8));
	}

	/** Sends a request to the servlet as the container does: in a thread without an interaction. */
	Answer send(String token, String method, String uri, Map<String, String> headers, String content)
			throws Exception {
		byte[] body = content.getBytes(StandardCharsets.ISO_8859_1);
		return send(token, method, uri, headers, body.length, new ByteArrayInputStream(body));
	}

	/** Sends a request whose body the client announces with the given length. */
	Answer send(String token, String method, String uri, Map<String, String> headers, long length, InputStream body)
			throws Exception {
		Map<String, String> sent = new HashMap<>(headers);
		if (token != null) {
			sent.put("Authorization", "Basic " + credential(token));
		}
		Answer answer = new Answer();
		HttpServletRequest request = request(method, uri, sent, length, body);
		HttpServletResponse response = answer.response();
		Throwable[] failure = new Throwable[1];
		Thread thread = new Thread(() -> {
			try {
				Assert.assertNull(ThreadContextManager.getInteraction());
				_filter.doFilter(request, response, (passedRequest, passedResponse) -> {
					if (uri.startsWith(BASE)) {
						_servlet.service(passedRequest, passedResponse);
					} else {
						answer._application = true;
					}
				});
			} catch (Throwable ex) {
				failure[0] = ex;
			}
		}, "webdav-request");
		thread.start();
		thread.join();
		if (failure[0] != null) {
			throw new AssertionError("The request failed.", failure[0]);
		}
		return answer;
	}

	private static HttpServletRequest request(String method, String uri, Map<String, String> headers, long length,
			InputStream body) {
		Map<String, Object> attributes = new HashMap<>();
		String path = uri.startsWith(BASE) ? URLDecoder.decode(uri.substring(BASE.length()), StandardCharsets.UTF_8) : "";
		return stub(HttpServletRequest.class, (proxy, called, args) -> switch (called.getName()) {
			case "getMethod" -> method;
			case "getRequestURI" -> uri;
			case "getContextPath" -> "/scriniarius";
			case "getServletPath" -> "/dav";
			case "getPathInfo" -> path.isEmpty() ? null : path;
			case "getHeader" -> headers.get(args[0]);
			case "getHeaders" -> Collections.enumeration(headers.containsKey(args[0]) ? List.of(headers.get(args[0])) : List.of());
			case "getContentLengthLong" -> Long.valueOf(length);
			case "getContentType" -> headers.get("Content-Type");
			case "getSession", "getParameter", "getQueryString" -> null;
			case "getInputStream" -> stream(body);
			case "getAttribute" -> attributes.get(args[0]);
			case "setAttribute" -> attributes.put((String) args[0], args[1]);
			case "removeAttribute" -> attributes.remove(args[0]);
			default -> throw new UnsupportedOperationException(called.toString());
		});
	}

	private static ServletInputStream stream(InputStream in) {
		return new ServletInputStream() {
			@Override
			public int read() throws IOException {
				return in.read();
			}

			@Override
			public int read(byte[] buffer, int offset, int length) throws IOException {
				return in.read(buffer, offset, length);
			}

			@Override
			public boolean isFinished() {
				throw new UnsupportedOperationException();
			}

			@Override
			public boolean isReady() {
				return true;
			}

			@Override
			public void setReadListener(ReadListener listener) {
				throw new UnsupportedOperationException();
			}
		};
	}

	private static <T> T stub(Class<T> type, InvocationHandler handler) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
	}

	/** What the servlet answered. */
	static final class Answer {

		int _status = 200;

		/** Whether the container was asked for its error page, which logs an error for a 404. */
		boolean _errorPage;

		/** Whether the request was left to the application, since it is not for the file access. */
		boolean _application;

		long _contentLength = -1;

		final StringWriter _body = new StringWriter();

		final Map<String, String> _headers = new HashMap<>();

		HttpServletResponse response() {
			PrintWriter writer = new PrintWriter(_body, true);
			return stub(HttpServletResponse.class, (proxy, called, args) -> {
				switch (called.getName()) {
					case "setStatus" -> _status = ((Integer) args[0]).intValue();
					case "sendError" -> {
						_status = ((Integer) args[0]).intValue();
						_errorPage = true;
					}
					case "setContentLength", "setContentLengthLong" -> _contentLength = ((Number) args[0]).longValue();
					case "getWriter" -> {
						return writer;
					}
					case "isCommitted" -> {
						return Boolean.FALSE;
					}
					case "setIntHeader" -> _headers.put((String) args[0], String.valueOf(args[1]));
					case "setHeader", "addHeader" -> _headers.put((String) args[0], (String) args[1]);
					case "setContentType" -> _headers.put("Content-Type", (String) args[0]);
					case "getOutputStream" -> {
						return output();
					}
					case "setDateHeader", "setCharacterEncoding" -> {
						// Not looked at.
					}
					default -> throw new UnsupportedOperationException(called.toString());
				}
				return null;
			});
		}

		private ServletOutputStream output() {
			return new ServletOutputStream() {
				@Override
				public void write(int b) {
					_body.write(b & 0xFF);
				}

				@Override
				public boolean isReady() {
					return true;
				}

				@Override
				public void setWriteListener(WriteListener listener) {
					throw new UnsupportedOperationException();
				}
			};
		}
	}
}
