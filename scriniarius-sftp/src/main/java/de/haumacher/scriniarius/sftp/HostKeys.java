/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter;
import org.apache.sshd.common.util.security.SecurityUtils;

import com.top_logic.basic.Logger;

/**
 * The keys the server proves its identity with. They are made once and stay the same, since a
 * device refuses a server whose key has changed.
 */
final class HostKeys {

	/** A type of key, one of which the server has each. */
	enum Type {
		RSA("rsa", "ssh-rsa", 3072),

		ECDSA("ecdsa", "ecdsa-sha2-nistp256", 256),

		ED25519("ed25519", "ssh-ed25519", 256);

		private final String _id;

		private final String _sshName;

		private final int _bits;

		Type(String id, String sshName, int bits) {
			_id = id;
			_sshName = sshName;
			_bits = bits;
		}

		/** The name of the type in file names. */
		String id() {
			return _id;
		}

		/** The name of the file with the private key. */
		String fileName() {
			return "ssh_host_" + _id + "_key";
		}
	}

	private static final Set<PosixFilePermission> OWNER_ONLY_FILE = PosixFilePermissions.fromString("rw-------");

	private static final Set<PosixFilePermission> OWNER_ONLY_FOLDER = PosixFilePermissions.fromString("rwx------");

	private HostKeys() {
		// No instances.
	}

	/**
	 * Reads the keys from the given folder and makes those that are missing.
	 *
	 * <p>
	 * A key that is there but cannot be read is an error in the log and left out. No new one is made
	 * in its place: the devices would refuse it, and the reason would be hard to find.
	 * </p>
	 *
	 * @throws IOException
	 *         If a new key cannot be stored.
	 */
	static Map<Type, KeyPair> load(Path folder) throws IOException, GeneralSecurityException {
		Map<Type, KeyPair> result = new EnumMap<>(Type.class);
		for (Type type : Type.values()) {
			Path file = folder.resolve(type.fileName());
			if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
				result.put(type, create(type, file));
				continue;
			}
			try {
				result.put(type, read(type, file));
			} catch (IOException | GeneralSecurityException | RuntimeException ex) {
				Logger.error("The key '" + file + "' of the SFTP server cannot be read and is not offered. "
					+ "Restore it, or delete the file to have a new one made, which every device has to be told.", ex,
					HostKeys.class);
			}
		}
		return result;
	}

	private static KeyPair read(Type type, Path file) throws IOException, GeneralSecurityException {
		try (InputStream in = Files.newInputStream(file)) {
			Iterable<KeyPair> keys =
				SecurityUtils.loadKeyPairIdentities(null, NamedResource.ofName(file.toString()), in, null);
			Iterator<KeyPair> iterator = keys == null ? null : keys.iterator();
			if (iterator == null || !iterator.hasNext()) {
				throw new IOException("There is no key in the file.");
			}
			KeyPair result = iterator.next();
			if (!type._sshName.equals(KeyUtils.getKeyType(result))) {
				throw new IOException("Not a key of the type " + type._sshName + ": " + KeyUtils.getKeyType(result));
			}
			return result;
		}
	}

	/**
	 * Makes a key and stores it. The file gets its name when it is complete, so that a crash leaves
	 * no half key.
	 */
	private static KeyPair create(Type type, Path file) throws IOException, GeneralSecurityException {
		KeyPair result = KeyUtils.generateKeyPair(type._sshName, type._bits);
		Path temp = file.resolveSibling(file.getFileName() + ".new");
		Files.deleteIfExists(temp);
		createFile(temp);
		try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
			OpenSSHKeyPairResourceWriter.INSTANCE.writePrivateKey(result, type.id(), null,
				Channels.newOutputStream(channel));
			channel.force(true);
		}
		Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
		Logger.info("Made the key '" + file + "' of the SFTP server.", HostKeys.class);
		return result;
	}

	/** Creates a folder only the user of the application may enter, unless it exists. */
	static void createFolder(Path folder) throws IOException {
		Files.createDirectories(folder);
		if (isPosix(folder)) {
			Files.setPosixFilePermissions(folder, OWNER_ONLY_FOLDER);
		}
	}

	/** Creates an empty file only the user of the application may read. */
	static void createFile(Path file) throws IOException {
		if (isPosix(file.getParent())) {
			Files.createFile(file, PosixFilePermissions.asFileAttribute(OWNER_ONLY_FILE));
		} else {
			Files.createFile(file);
		}
	}

	private static boolean isPosix(Path folder) throws IOException {
		return Files.getFileStore(folder).supportsFileAttributeView("posix");
	}

}
