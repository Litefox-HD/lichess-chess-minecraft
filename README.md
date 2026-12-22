# Lichess Chess (NeoForge 1.21.1)

A craftable chessboard block with a GUI. Play on Lichess, or challenge friends on your Minecraft server or on Lichess.
Custom 3D piece models, Lichess piece icons in the GUI, drag and drop.

## Logging in to Lichess
Open the chess GUI, go to the **Lichess** tab and press **Log in with Lichess**. Your browser opens lichess.org, you approve
the login there and are done: no token has to be created, copied or typed into the chat. The mod asks for the permissions
"play games with the board API" and "create, accept and decline challenges". The login is kept in memory only, so you press
the button again after restarting the game. Every player logs in separately.
(`/lichess token <token>` still works as a fallback, but a token typed into the chat stays in the chat history and server log.)

## Chat messages
The mod only writes what you must know into the chat (answers to commands, errors, challenges, draw offers, the result of a game).
Status messages like "Your move" or "Game started" are off by default. `/lichess log on` shows them, `/lichess log off` hides them again.
The setting is remembered per player.

## Crafting
```
W B W      W = white wool
B W B      B = black wool
P P P      P = any planks
```
(Also in the creative inventory under Functional Blocks.)

## Playing
Right-click the board block to open the GUI. Drag a piece onto the target square (clicking works too).
A pawn on the last rank opens a Queen/Rook/Bishop/Knight choice.
- Click or hold a piece: its legal moves are shown (dots, frames around captures).
- Above and below the board you see avatar, name and Elo of both players. Minecraft players show their skin face; Lichess has no profile pictures, so Lichess opponents show their king. Lichess games use the Lichess rating (a "?" means provisional). Games between players on the server use a simple server-side Elo (start 1200, K=32), saved in the world folder (lichesschess_elo.json).
- Lichess games show both clocks above and below the board (the running one is green, red under 20 seconds).
- Right mouse button: drag to draw arrows, click to mark a square. Dragging the same arrow again removes it.
  A left click or any move clears the annotations. Annotations are only visible to you.

## Challenges
| Command | What it does |
|---|---|
| `/lichess challenge player <name>` | Challenge a player on this server (no Lichess account needed, no clock, full rules) |
| `/lichess challenge lichess <user> [min] [inc]` | Challenge a Lichess user (casual, default 10+0); they accept on Lichess |
| `/lichess accept` / `/lichess decline` | Answer a challenge (chat buttons and GUI buttons do the same) |
| `/lichess seek [min] [inc]` | Open seek on Lichess (the GUI has 3+0, 10+0, 15+10 buttons) |
| `/lichess resign` | Resign |
| `/lichess move e2e4` | Typed move (backup) |

Incoming Lichess challenges from your friends also show up in chat and in the GUI.
The board blocks in the world show the game that moved last.

## Elo and profile pictures (games between players on the server)
- Every player starts at Elo 1200. A win raises the rating, a loss lowers it (K = 32, never below 100). Ratings, wins, losses and draws are saved in the world folder (`lichesschess_ratings.txt`).
- `/lichess elo [player]` shows a rating and record, `/lichess leaderboard` the top 10.
- **Profile picture:** open the chess GUI and drop an image file (PNG, JPG, GIF, BMP) onto the Minecraft window. It is cropped to a square, scaled to 64x64 and uploaded. Your opponents on the server see it next to your name. `/lichess avatar remove` deletes it. Without an upload, your Minecraft skin face is shown.

## Draws and bots
- **Draw:** the GUI has a "Draw" button (or `/lichess draw`). Your opponent gets Accept/Decline buttons in chat and in the GUI (`/lichess draw accept|decline`). This works in Lichess games and in games on the server. Making a move declines an open offer. Draws by stalemate, insufficient material, the fifty-move rule and threefold repetition are detected automatically in server games.
- **Play against a bot:** open the **Bot** tab in the GUI, choose a level (1-8) and a color, then press
  - **Server**: the bot runs on your server. Unrated (no Elo change). Without any setup the built-in engine plays (level 1 plays randomly, level 8 is roughly club level). If a Stockfish is installed it is used automatically and plays far stronger: either `stockfish` is on the PATH, or you set `stockfish_path=...` in `config/lichesschess.properties` (created on first use). Also available as `/lichess bot <level>`.
  - **Lichess**: a casual, untimed game against Lichess's own Stockfish (levels 1-8). Needs the Lichess login.
- The bot accepts a draw offer only when it thinks it is clearly worse.

## Look
- The last move is highlighted on the board (start and target square).
- GUI pieces are the Lichess (cburnett) set rendered at 128x128 with smooth scaling.
- The chessboard block has a wooden frame with a raised rim; it shows the current position with 3D pieces.

## Tests
`./gradlew test` runs the JUnit tests in `src/test/java`: move generation (perft on well-known positions), castling,
en passant, promotion, check/checkmate/stalemate, the draw rules (repetition, fifty moves, insufficient material),
FEN parsing errors, the built-in bot, Stockfish over UCI (skipped if none is installed), Elo and avatar handling.
