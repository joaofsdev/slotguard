# Records docs/images/race.gif: twenty customers try to book the same slot at the same instant.
#
# From the repository root, with BASE_URL pointing at the API to race against (it creates throwaway
# accounts there, see scripts/race.sh). The committed GIF was recorded against a local instance:
#   docker build -t slotguard-vhs docs/demo
#   docker run --rm -v "$PWD:/vhs" -e BASE_URL=http://host.docker.internal:8080 slotguard-vhs docs/demo/race.tape
# (Git Bash on Windows: prefix with MSYS_NO_PATHCONV=1 and use "$(pwd -W):/vhs".)
#
# The setup runs hidden first: seconds locally, a minute or two on the free instance (BCrypt on 0.1 CPU).

Output docs/images/race.gif

Set Shell "bash"
Set FontSize 18
Set Width 1240
Set Height 290
Set Padding 24
Set Theme "Catppuccin Mocha"
Set TypingSpeed 35ms
Set WaitTimeout 5m

Hide
Type "scripts/race.sh prepare > /dev/null && clear"
Enter
Wait
Show

Type "# 20 customers, one slot, the same instant"
Enter
Type "scripts/race.sh fire"
Sleep 300ms
Enter
Wait
Sleep 5s
