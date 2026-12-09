package com.freedomclient.cosmetic;

/**
 * Chess Cape: una pieza de ajedrez de marfil y oro, al estilo clásico de torneo, que va cambiando (peón, caballo,
 * alfil, torre, reina y rey): cada una se queda 1,2 s con un destello y se funde con la siguiente en 0,48 s, con un
 * resplandor dorado. Dentro de un marco real de terciopelo morado con piececitas de oro, joyas y una corona.
 */
public class ChessCapeCosmetic extends FrameCapeCosmetic {
	private static final int PIECES = 6;
	private static final long[] PIECE = {600, 600, 80, 80, 80, 80, 80, 80};

	public ChessCapeCosmetic() {
		super("Chess Cape", "Animated cape: a classic ivory and gold chess piece that fades from pawn to knight, bishop, rook, queen and king, "
				+ "in a royal velvet frame with gold pieces, jewels and a crown.", "cape_chess", PIECES * PIECE.length, durations());
	}

	private static long[] durations() {
		long[] all = new long[PIECES * PIECE.length];
		for (int i = 0; i < all.length; i++) all[i] = PIECE[i % PIECE.length];
		return all;
	}
}
