#!/system/bin/sh
# zapert runtime. Runs as root (su) from /data/adb/zapert, started by the app.
#   zapert.sh start <strategy_id> [ws 0|1]       last line: OK | FAIL <reason>
#   zapert.sh stop                               last line: OK | FAIL <reason>
#   zapert.sh status                             last line: STATE running <pid> <sid> <ws> <since> | STATE stopped
#   zapert.sh stats                              last line: packets handled by the rules (decimal)
#   zapert.sh reload                             last line: OK | FAIL <reason>  (re-read lists, keep connections)
# Any other last line means the command itself failed: callers must treat it as "unknown".

DIR=/data/adb/zapert
SELF=$DIR/zapert.sh
BIN=$DIR/bin
LUA=$DIR/lua
LISTS=$DIR/lists
STRAT=$DIR/strategies
NFQWS=$BIN/nfqws2
PIDFILE=$DIR/nfqws2.pid      # "<pid> <starttime>" of the running nfqws2, written by the watchdog
WDFILE=$DIR/watchdog.pid     # "<pid> <starttime>" of the watchdog
STATEFILE=$DIR/state         # "<sid> <ws> <since>" while zapert should run; removing it stops the watchdog
READY=$DIR/ready             # watchdog -> start: "ok" or "fail"
LOCK=$DIR/.lock
LOG=$DIR/zapert.log

QNUM=201
FWMARK=0x40000000
PORTS_TCP=80,443,2053,2083,2087,2096,8443
PORTS_UDP=443,19294:19344,50000:50100
PKT_OUT=9
PKT_IN=3
CH_OUT=zapert_out
CH_IN=zapert_in
IPTW=5                       # seconds to wait for the xtables lock (never forever)

log() { echo "$(date '+%H:%M:%S') $*" >> "$LOG"; }

# ---------- process identity ----------
# A pid alone is not an identity: after a crash or reboot it can belong to an unrelated process.
# We store "<pid> <starttime>" (field 22 of /proc/<pid>/stat) and check both, plus what it runs.

starttime() { sed 's/.*) //' "/proc/$1/stat" 2>/dev/null | cut -d' ' -f20; }

record() { echo "$1 $(starttime "$1")" > "$2"; }

# alive_rec <file> <kind>: the recorded process still exists and is what we started
alive_rec() {
	[ -f "$1" ] || return 1
	{ read -r P T < "$1"; } 2>/dev/null || return 1
	[ -n "$P" ] && [ -n "$T" ] && [ "$(starttime "$P")" = "$T" ] || return 1
	case "$2" in
		nfqws) case "$(readlink "/proc/$P/exe" 2>/dev/null)" in "$NFQWS"|"$NFQWS (deleted)") return 0 ;; esac; return 1 ;;
		watchdog) case "$(tr '\0' ' ' < "/proc/$P/cmdline" 2>/dev/null)" in "sh $SELF __watchdog "*) return 0 ;; esac; return 1 ;;
	esac
}

# every process running our nfqws2 binary, whoever started it (catches orphans).
# pidof first: checking the exe link of every process on the phone forks ~1000 times (a minute).
our_nfqws_pids() {
	for P in $(pidof nfqws2 2>/dev/null); do
		case "$(readlink "/proc/$P/exe" 2>/dev/null)" in
			"$NFQWS"|"$NFQWS (deleted)") echo "$P" ;;
		esac
	done
}

# ---------- lock: one control command at a time (app, tile, boot job, update) ----------

# The holder is "<pid> <starttime>": a pid alone may belong to another process after a reboot.
# A lock without a holder record older than 5 s is from a command that died right after mkdir.
lock() {
	i=0
	while ! mkdir "$LOCK" 2>/dev/null; do
		if { read -r H HT < "$LOCK/pid"; } 2>/dev/null && [ -n "$H" ]; then
			[ "$(starttime "$H")" = "$HT" ] || { rm -rf "$LOCK"; continue; }
		else
			M=$(stat -c %Y "$LOCK" 2>/dev/null) || continue
			[ $(($(date +%s) - M)) -gt 5 ] && { rm -rf "$LOCK"; continue; }
		fi
		i=$((i + 1)); [ $i -gt 150 ] && return 1  # 15 s
		sleep 0.1
	done
	trap 'rm -rf "$LOCK"' EXIT
	record $$ "$LOCK/pid"
}

# ---------- iptables ----------
# Only the phone's own traffic (OUTPUT/INPUT), not what goes through a VPN tunnel (tun*): inside the
# tunnel it would be wasted work, the VPN's own outer packets are still handled. Only the first packets of a connection go to nfqws2
# (connbytes), except with YouTube WS on: its wssize_compensate has to fix the TCP window of EVERY
# outgoing packet of a googlevideo connection, so outgoing TCP 443 is then queued whole (costs CPU).

# rules_v <iptables|ip6tables> <ws>: all or nothing for one protocol
rules_v() {
	T=$1; WS=$2
	IPT="$T -w $IPTW -t mangle"
	JNFQ="-j NFQUEUE --queue-num $QNUM --queue-bypass"
	NOMARK="-m mark ! --mark $FWMARK/$FWMARK"
	CB_OUT="-m connbytes --connbytes-dir=original --connbytes-mode=packets --connbytes 1:$PKT_OUT"
	CB_IN="-m connbytes --connbytes-dir=reply --connbytes-mode=packets --connbytes 1:$PKT_IN"
	{ $IPT -N $CH_OUT || $IPT -F $CH_OUT; } 2>>"$LOG" || return 1
	{ $IPT -N $CH_IN || $IPT -F $CH_IN; } 2>>"$LOG" || return 1
	$IPT -A $CH_OUT -o tun+ -j RETURN 2>>"$LOG" || return 1
	$IPT -A $CH_IN -i tun+ -j RETURN 2>>"$LOG" || return 1
	if [ "$WS" = "1" ]; then
		$IPT -A $CH_OUT $NOMARK -p tcp --dport 443 $JNFQ 2>>"$LOG" || return 1
	fi
	if $IPT -A $CH_OUT $NOMARK -p tcp -m multiport --dports $PORTS_TCP $CB_OUT $JNFQ 2>>"$LOG"; then
		$IPT -A $CH_OUT $NOMARK -p udp -m multiport --dports $PORTS_UDP $CB_OUT $JNFQ 2>>"$LOG" || return 1
		$IPT -A $CH_IN -p tcp -m multiport --sports $PORTS_TCP $CB_IN $JNFQ 2>>"$LOG" || return 1
	elif $T -m connbytes -h >/dev/null 2>&1; then
		return 1  # connbytes exists, the rule failed for another reason (xtables lock...): do not guess
	else
		# no connbytes in this kernel: queue everything on these ports (more CPU, still works)
		log "$T: connbytes нет, правила без ограничения пакетов"
		$IPT -A $CH_OUT $NOMARK -p tcp -m multiport --dports $PORTS_TCP $JNFQ 2>>"$LOG" || return 1
		$IPT -A $CH_OUT $NOMARK -p udp -m multiport --dports $PORTS_UDP $JNFQ 2>>"$LOG" || return 1
		$IPT -A $CH_IN -p tcp -m multiport --sports $PORTS_TCP --tcp-flags SYN,ACK SYN,ACK $JNFQ 2>>"$LOG" || return 1
	fi
	# Appended, not inserted first: a queued packet that nfqws2 accepts skips the REST of the chain,
	# and the system has its own mangle rules there (connmark for routing, QoS marks).
	# INPUT before OUTPUT: the SYN-ACK of the first queued SYN must not slip past.
	$IPT -A INPUT -j $CH_IN 2>>"$LOG" || return 1
	$IPT -A OUTPUT -j $CH_OUT 2>>"$LOG" || return 1
	log "$T: правила добавлены"
}

rules_del_v() {
	T=$1; IPT="$T -w $IPTW -t mangle"
	# POSTROUTING/PREROUTING: left over by older versions that had a tethering mode
	for H in OUTPUT POSTROUTING; do while $IPT -D $H -j $CH_OUT 2>/dev/null; do :; done; done
	for H in INPUT PREROUTING; do while $IPT -D $H -j $CH_IN 2>/dev/null; do :; done; done
	for C in $CH_OUT $CH_IN; do
		if $IPT -S $C >/dev/null 2>&1; then $IPT -F $C 2>>"$LOG"; $IPT -X $C 2>>"$LOG"; fi
	done
	# verify: nothing of ours may remain. Only "no such chain" proves it; a failed read (xtables lock,
	# denied) proves nothing and counts as failure.
	chain_gone "$IPT" $CH_OUT && chain_gone "$IPT" $CH_IN
}

chain_gone() {
	CG_OUT=$($1 -S $2 2>&1) && return 1
	case "$CG_OUT" in *"No chain"*|*"does not exist"*) return 0 ;; esac
	log "проверка цепочки $2: $CG_OUT"
	return 1
}

have() { command -v "$1" >/dev/null 2>&1; }

# IPv4 is required; IPv6 is best effort (some kernels/ROMs lack ip6tables NFQUEUE)
rules_add() {
	have iptables || { log "нет iptables"; return 1; }
	rules_v iptables "$1" || { log "iptables: не удалось добавить правила"; rules_del_v iptables; return 1; }
	if have ip6tables; then
		rules_v ip6tables "$1" || { log "ip6tables: правила не добавлены, IPv6 пойдёт без обхода"; rules_del_v ip6tables; }
	fi
	return 0
}

# (own variable name: stop() keeps its result elsewhere, mksh variables are global)
rules_del() {
	RD_FAIL=0
	for T in iptables ip6tables; do have $T && { rules_del_v $T || { log "$T: правила не удалились"; RD_FAIL=1; }; }; done
	return $RD_FAIL
}

# ---------- nfqws2 + watchdog ----------

# Runs only inside the watchdog process. Starts nfqws2 as its child; sets NFQ_PID.
# launch <strategy> <ws>: lines between #ws-begin and #ws-end are used only with ws=1.
launch() {
	# the strategy file and options are fixed BEFORE `set --` clears the positional parameters
	SFILE=$STRAT/$1.txt; USE_WS=$2; IN_WS=0
	[ -r "$SFILE" ] || { log "нет файла стратегии $1"; return 1; }
	set --
	while IFS= read -r L || [ -n "$L" ]; do
		case "$L" in
			'#ws-begin') IN_WS=1; continue ;;
			'#ws-end') IN_WS=0; continue ;;
		esac
		[ "$IN_WS" = 1 ] && [ "$USE_WS" != 1 ] && continue
		case "$L" in ''|'#'*) continue ;; esac
		L=$(printf '%s' "$L" | sed "s#@LUA@#$LUA/#g; s#@LISTS@#$LISTS/#g; s#@BIN@#$BIN/#g")
		set -- "$@" "$L"
	done < "$SFILE"
	[ $# -gt 0 ] || { log "стратегия $SFILE пустая"; return 1; }
	cd "$DIR" || return 1
	EXEDIR="$DIR" "$NFQWS" --qnum=$QNUM --fwmark=$FWMARK --uid=0:0 "$@" < /dev/null >> "$LOG" 2>&1 &
	NFQ_PID=$!
	record $NFQ_PID "$PIDFILE"
}

# The watchdog owns nfqws2: starts it, blocks in `wait` (no polling, no wakeups while it runs) and
# restarts it if it dies. First run: reports "ok" after nfqws2 survived 2 s, else "fail".
# Gives up after 5 restarts within any 5 minutes and then removes the rules.
watchdog() {
	SID=$1; WSOPT=$2; NFQ_PID=
	trap '' HUP
	trap '[ -n "$NFQ_PID" ] && kill $NFQ_PID 2>/dev/null; rm_own; exit 0' TERM
	record $$ "$WDFILE"
	if ! launch "$SID" "$WSOPT"; then echo fail > "$READY"; rm -f "$WDFILE"; exit 1; fi
	sleep 2
	if ! kill -0 $NFQ_PID 2>/dev/null; then
		log "nfqws2 завершился сразу, смотри строки выше"
		echo fail > "$READY"; rm -f "$PIDFILE" "$WDFILE"; exit 1
	fi
	echo ok > "$READY"
	RESTARTS=""
	while :; do
		wait $NFQ_PID
		NFQ_PID=  # collected: the number may be reused, never signal it again
		mine || break
		NOW=$(date +%s); KEEP=""
		for X in $RESTARTS; do [ $((NOW - X)) -lt 300 ] && KEEP="$KEEP $X"; done
		RESTARTS="$KEEP $NOW"
		set -- $RESTARTS
		if [ $# -gt 5 ]; then
			log "сторож: nfqws2 падает слишком часто, больше не перезапускаю; правила сняты"
			rm -f "$STATEFILE"; rules_del
			break
		fi
		log "сторож: nfqws2 завершился, перезапуск ($#)"
		sleep 2
		mine || break
		launch "$SID" "$WSOPT" || { rm -f "$STATEFILE"; rules_del; break; }
	done
	rm_own
}

# watchdog only: zapert should still run with OUR settings and nobody replaced us as the watchdog
mine() {
	[ -f "$STATEFILE" ] || return 1
	{ read -r MS MW _ < "$STATEFILE"; } 2>/dev/null && [ "$MS $MW" = "$SID $WSOPT" ] || return 1
	{ read -r MP _ < "$WDFILE"; } 2>/dev/null && [ "$MP" = "$$" ]
}

# watchdog only: remove the pid records, but only if they are still ours
rm_own() {
	{ read -r MP _ < "$WDFILE"; } 2>/dev/null && [ "$MP" = "$$" ] || return 0
	rm -f "$PIDFILE" "$WDFILE"
}

# Stops the watchdog (it kills its nfqws2), then kills any nfqws2 of ours left. Returns 1 if one survived.
kill_all() {
	if alive_rec "$WDFILE" watchdog; then
		read -r W _ < "$WDFILE"; kill "$W" 2>/dev/null
		i=0; while kill -0 "$W" 2>/dev/null && [ $i -lt 30 ]; do sleep 0.1; i=$((i + 1)); done
	fi
	for P in $(our_nfqws_pids); do kill "$P" 2>/dev/null; done
	i=0; while [ -n "$(our_nfqws_pids)" ] && [ $i -lt 20 ]; do sleep 0.1; i=$((i + 1)); done
	for P in $(our_nfqws_pids); do kill -9 "$P" 2>/dev/null; done
	sleep 0.1
	rm -f "$PIDFILE" "$WDFILE"
	[ -z "$(our_nfqws_pids)" ]
}

# ---------- commands ----------

start() {
	SID=$1; WS=${2:-0}
	case "$WS" in 0|1) ;; *) echo "FAIL bad_option"; return 1 ;; esac
	case "$SID" in ''|*[!a-z0-9_]*) echo "FAIL bad_strategy"; return 1 ;; esac
	[ -r "$STRAT/$SID.txt" ] || { echo "FAIL no_strategy"; return 1; }
	[ -x "$NFQWS" ] || chmod 755 "$NFQWS" 2>/dev/null
	[ -x "$NFQWS" ] || { echo "FAIL no_nfqws"; return 1; }

	rm -f "$STATEFILE" "$READY"
	kill_all || { echo "FAIL old_process"; return 1; }
	rules_del || { echo "FAIL rules"; return 1; }
	: > "$LOG"
	log "старт: стратегия $SID, YouTube WS $WS"

	# KernelSU/Magisk may run su inside the app's cgroup (uid_*/pid_*). Android kills that whole
	# cgroup when the app is removed, freezes it in the background, and the phantom process killer
	# (12+) watches it. Move to the root cgroup first; the watchdog and nfqws2 inherit it.
	for C in /sys/fs/cgroup /acct /dev/cpuctl; do
		[ -f "$C/cgroup.procs" ] && echo $$ > "$C/cgroup.procs" 2>/dev/null
	done
	CG=$(grep '^0::' /proc/$$/cgroup 2>/dev/null)
	log "cgroup: $CG"
	case "$CG" in *uid_*) log "внимание: процесс остался в группе приложения, при заморозке приложения обход может встать" ;; esac

	echo "$SID $WS $(date +%s)" > "$STATEFILE"
	nohup sh "$SELF" __watchdog "$SID" "$WS" < /dev/null > /dev/null 2>&1 &

	# the watchdog answers within ~2 s: ok (nfqws2 survived init) or fail
	i=0; while [ ! -f "$READY" ] && [ $i -lt 60 ]; do sleep 0.1; i=$((i + 1)); done
	if [ "$(cat "$READY" 2>/dev/null)" != ok ]; then
		rm -f "$STATEFILE"; kill_all
		echo "FAIL nfqws"; return 1
	fi
	if ! rules_add "$WS"; then
		rm -f "$STATEFILE"; kill_all; rules_del
		echo "FAIL rules"; return 1
	fi
	# nfqws2 must still be alive after the rules went in
	if ! alive_rec "$PIDFILE" nfqws; then
		rm -f "$STATEFILE"; kill_all; rules_del
		echo "FAIL nfqws"; return 1
	fi
	read -r P _ < "$PIDFILE"
	log "запущен, pid $P"
	echo OK
}

stop() {
	rm -f "$STATEFILE" "$READY"
	STOP_RESULT=OK
	kill_all || { log "nfqws2 не остановился"; STOP_RESULT="FAIL process"; }
	rules_del || STOP_RESULT="FAIL rules"
	log "остановлен"
	echo "$STOP_RESULT"
	[ "$STOP_RESULT" = OK ]
}

status() {
	if [ -f "$STATEFILE" ] && alive_rec "$PIDFILE" nfqws; then
		read -r P _ < "$PIDFILE"
		echo "STATE running $P $(cat "$STATEFILE")"
	else
		echo "STATE stopped"
	fi
}

# hostlists/ipsets changed: nfqws2 re-reads them on SIGHUP. Unlike a restart this keeps the state of
# open connections (YouTube WS window compensation lives there).
reload() {
	alive_rec "$PIDFILE" nfqws || { echo "FAIL not_running"; return 1; }
	read -r P _ < "$PIDFILE"
	kill -HUP "$P" 2>/dev/null || { echo "FAIL signal"; return 1; }
	sleep 0.3
	alive_rec "$PIDFILE" nfqws || { echo "FAIL nfqws"; return 1; }
	log "списки перечитаны"
	echo OK
}

# sum of rule counters, added in awk (mksh arithmetic is 32-bit)
stats() {
	for T in iptables ip6tables; do
		have $T || continue
		for C in $CH_OUT $CH_IN; do $T -w $IPTW -t mangle -L $C -v -n -x 2>/dev/null | awk 'NR>2 {print $1}'; done
	done | awk '{s+=$1} END {printf "%.0f\n", s}'
}

case "$1" in
	__watchdog) watchdog "$2" "$3" ;;
	start) lock || { echo "FAIL busy"; exit 1; }; start "$2" "$3" ;;
	stop) lock || { echo "FAIL busy"; exit 1; }; stop ;;
	status) status ;;
	stats) stats ;;
	reload) lock || { echo "FAIL busy"; exit 1; }; reload ;;
	*) echo "usage: $0 start <id> [0|1] | stop | status | stats | reload"; exit 2 ;;
esac
