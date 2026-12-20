package dev.lichesschess;

import java.util.function.Consumer;

/** Lets the common code call into client-only code without loading client classes on a dedicated server. */
public class ClientHooks {
    public static volatile Consumer<AvatarPayload> avatarHandler;
}
