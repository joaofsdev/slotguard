# Records docs/images/race.gif against production: twenty customers try to book the same slot at
# the same instant. It creates throwaway accounts there (one provider, 20 customers; see
# scripts/race.sh). Wake the instance first: open https://slotguard-bygh.onrender.com/actuator/health
#
# From the repository root:
#   docker build -t slotguard-vhs docs/demo
#   docker run --rm -v "$PWD:/vhs" slotguard-vhs docs/demo/race.tape
# (Git Bash on Windows: prefix with MSYS_NO_PATHCONV=1 and use "$(pwd -W):/vhs".)
#
# The setup runs hidden first; on the free instance it takes a minute or two (BCrypt on 0.1 CPU).
# The visible command names the same BASE_URL, and race.sh fire refuses one that was not prepared.

Output docs/images/race.gif

Set Shell "bash"
Set FontSize 18
Set Width 1240
Set Height 290
Set Padding 24
Set Theme "Catppuccin Mocha"
Set TypingSpeed 35ms
Set WaitTimeout 5m

Env BASE_URL "https://slotguard-bygh.onrender.com"

Hide
Type "scripts/race.sh prepare > /dev/null && clear"
Enter
Wait
Show

Type "# 20 customers, one slot, the same instant"
Enter
Type "BASE_URL=https://slotguard-bygh.onrender.com scripts/race.sh fire"
Sleep 300ms
Enter
Wait
Sleep 5s
