package kniet.capypad.config;

import java.util.regex.Pattern;

/**
 * The client's address as the log may hold it. It comes from {@code HttpServletRequest.getRemoteAddr()}, the same source
 * {@link RequestRateFilter} counts by and trusts for the reasons given there. It is still text of a header, so only the
 * characters of an address get into the log: no line breaks that would forge an entry, and nothing long.
 */
public final class ClientAddress {

    /** The longest text form of an IPv6 address, one with an IPv4 address at its end. */
    private static final int MAX_LENGTH = 45;

    private static final Pattern NOT_IN_ADDRESS = Pattern.compile("[^0-9a-fA-F:.]");

    private ClientAddress() {}

    /** {@code address} with every foreign character replaced by {@code ?}, cut to the length of an address. */
    public static String forLog(String address) {
        if (address == null || address.isBlank()) {
            return "unknown";
        }
        String start = address.length() > MAX_LENGTH ? address.substring(0, MAX_LENGTH) : address;
        return NOT_IN_ADDRESS.matcher(start).replaceAll("?");
    }
}
