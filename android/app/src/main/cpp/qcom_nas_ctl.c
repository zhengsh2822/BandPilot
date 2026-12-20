/*
 * BandPilot · Qualcomm QMI NAS 频段控制小工具（arm64，Android 10+，需 root）
 *
 * 通过 Android 的 QRTR 传输（AF_QIPCRTR，SOCK_DGRAM）直接与高通 NAS / DMS 服务通信：
 *   - get      读取当前 RAT / LTE（低 64 + 扩展） / NR-SA / NR-NSA 频段掩码
 *   - hardware 读取调制解调器上报的硬件支持频段（DMS GET_BANDS）
 *   - set      写入频段掩码（QMI NAS SET，秒级生效，不需要重启 modem）
 *   - reset    把 LTE / NR-SA / NR-NSA / GSM+WCDMA 全部恢复为硬件支持的频段（自动全频段）
 *
 * 协议字段与 TLV 编号来自公开的 Qualcomm QMI NAS 资料与社区逆向结论：
 *   MSG_BIND=0x0045, MSG_SET=0x0033, MSG_GET=0x0034, DMS_MSG_GET_BANDS=0x0045
 *   请求 TLV：0x11 RAT 模式；0x12 GSM/WCDMA 掩码；0x15 LTE 掩码（B1-64，8 字节）；
 *             0x24 LTE 扩展掩码（32 字节）；0x2B NR 合并掩码；0x2F NR-SA；0x30 NR-NSA；
 *             0x17 持续时间（固定 1 字节 0x01，永久生效）
 *   NR 掩码固件差异：新固件支持 0x2F/0x30 独立掩码；旧固件（如 SM8250 / 小米 10）只认 0x2B 合并掩码，
 *             对 0x2F/0x30 返回 QMI_ERR_INVALID_ARG(0x0011)。因此写入时两条路径任一成功即算成功。
 *   响应 TLV：0x02 结果（u16 result/u16 error）；0x11 RAT；0x12 legacy；0x15 LTE；
 *             0x23 LTE 扩展；0x2B 长度 4 时为首字节 NR 模式；0x2C NR-SA；0x2D NR-NSA
 *   DMS GET_BANDS 响应：0x01 legacy（8 字节）、0x10 LTE 低 8 字节、0x12 LTE 频段列表、0x13 NR 频段列表
 *
 * 编译（NDK clang，arm64）：
 *   aarch64-linux-android29-clang -O2 -s -Wall -o qcom-nas-ctl qcom_nas_ctl.c
 */
#include <arpa/inet.h>
#include <errno.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

#define Q_AF 42 /* AF_QIPCRTR */
#define Q_QRTR_CTRL_NODE 1u
#define Q_QRTR_PORT_CTRL 0xFFFFFFFEu
#define Q_TYPE_NEW_LOOKUP 0x0Au
#define Q_TYPE_NEW_SERVER 0x04u
#define Q_NAS_SERVICE 3u
#define Q_DMS_SERVICE 2u
#define Q_INSTANCE 1u
#define Q_MSG_SET 0x0033u
#define Q_MSG_GET 0x0034u
#define Q_MSG_BIND 0x0045u
#define Q_DMS_GET_BANDS 0x0045u

#define TLV_RESULT 0x02u
#define TLV_MODE 0x11u
#define TLV_LEGACY 0x12u
#define TLV_LTE 0x15u
#define TLV_DURATION 0x17u
#define TLV_EXT_LTE_GET 0x23u
#define TLV_EXT_LTE_SET 0x24u
#define TLV_NR_COMBINED 0x2Bu
#define TLV_NR_SA_GET 0x2Cu
#define TLV_NR_NSA_GET 0x2Du
#define TLV_NR_SA_SET 0x2Fu
#define TLV_NR_NSA_SET 0x30u

struct sockaddr_qrtr {
    uint16_t family;
    uint16_t pad;
    uint32_t node;
    uint32_t port;
};

struct qrtr_ctrl_pkt {
    uint32_t command;
    uint32_t service;
    uint32_t instance;
    uint32_t node;
    uint32_t port;
};

static uint16_t get16(const uint8_t *p) { return (uint16_t)(p[0] | ((uint16_t)p[1] << 8)); }
static void put16(uint8_t *p, uint16_t v) { p[0] = (uint8_t)v; p[1] = (uint8_t)(v >> 8); }

static uint16_t next_txid(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 1;
    uint16_t t = (uint16_t)((uint64_t)ts.tv_nsec ^ (uint64_t)ts.tv_sec ^ ((uint64_t)ts.tv_nsec >> 16));
    return t ? t : 1;
}

static void sleep_ms(int ms) {
    struct timespec req = { ms / 1000, (long)(ms % 1000) * 1000000L };
    nanosleep(&req, NULL);
}

static int set_timeout(int fd, int sec) {
    struct timeval tv = { sec, 0 };
    return setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
}

/* 通过 QRTR 控制服务解析出目标服务（NAS/DMS）的 node/port。 */
static int discover_service(uint32_t service, uint32_t *node, uint32_t *port) {
    int fd = socket(Q_AF, SOCK_DGRAM, 0);
    if (fd < 0) return 0;
    if (set_timeout(fd, 2) < 0) { close(fd); return 0; }
    struct sockaddr_qrtr ctrl;
    memset(&ctrl, 0, sizeof(ctrl));
    ctrl.family = Q_AF;
    ctrl.node = Q_QRTR_CTRL_NODE;
    ctrl.port = Q_QRTR_PORT_CTRL;
    struct qrtr_ctrl_pkt q;
    memset(&q, 0, sizeof(q));
    q.command = Q_TYPE_NEW_LOOKUP;
    q.service = service;
    q.instance = Q_INSTANCE;
    int found = 0;
    for (int t = 0; t < 3 && !found; t++) {
        ssize_t n = sendto(fd, &q, sizeof(q), 0, (struct sockaddr *)&ctrl, sizeof(ctrl));
        if (n != (ssize_t)sizeof(q)) continue;
        for (;;) {
            struct qrtr_ctrl_pkt r;
            n = recvfrom(fd, &r, sizeof(r), 0, NULL, NULL);
            if (n < 0) break;
            if (n == (ssize_t)sizeof(r) && r.command == Q_TYPE_NEW_SERVER &&
                r.service == service && r.instance == Q_INSTANCE && r.port != 0) {
                *node = r.node;
                *port = r.port;
                found = 1;
                break;
            }
        }
    }
    close(fd);
    return found;
}

static int connect_qrtr(uint32_t service, int timeout_sec) {
    uint32_t node = 0, port = 0;
    if (!discover_service(service, &node, &port)) return -1;
    int fd = socket(Q_AF, SOCK_DGRAM, 0);
    if (fd < 0) return -1;
    if (set_timeout(fd, timeout_sec) < 0) { close(fd); return -1; }
    struct sockaddr_qrtr addr;
    memset(&addr, 0, sizeof(addr));
    addr.family = Q_AF;
    addr.node = node;
    addr.port = port;
    if (connect(fd, (struct sockaddr *)&addr, sizeof(addr)) < 0) { close(fd); return -1; }
    return fd;
}

/* 发送一条 QMI 请求并等待匹配 txid/msgid 的响应（跳过无关 indication）。 */
static int qmi_exchange(int fd, uint16_t msg, const uint8_t *pl, uint16_t plen,
                        uint8_t *rsp, size_t cap, size_t *rn) {
    uint8_t req[800];
    if ((size_t)plen + 7 > sizeof(req)) return 0;
    uint16_t t = next_txid();
    req[0] = 0;
    put16(req + 1, t);
    put16(req + 3, msg);
    put16(req + 5, plen);
    if (plen > 0) memcpy(req + 7, pl, plen);
    ssize_t n = send(fd, req, (size_t)plen + 7, 0);
    if (n != (ssize_t)((size_t)plen + 7)) return 0;
    for (int skipped = 0; skipped < 24; ) {
        n = recv(fd, rsp, cap, 0);
        if (n < 0) return 0;
        if (n >= 7 && rsp[0] == 2 && get16(rsp + 1) == t && get16(rsp + 3) == msg) {
            *rn = (size_t)n;
            return 1;
        }
        skipped++;
    }
    return 0;
}

static int parse_result_ok(const uint8_t *r, size_t n) {
    if (n < 7) return 0;
    size_t end = 7u + get16(r + 5);
    if (end > n) end = n;
    size_t p = 7;
    while (p + 3 <= end) {
        uint8_t id = r[p];
        uint16_t len = get16(r + p + 1);
        const uint8_t *v = r + p + 3;
        if (p + 3u + len > end) return 0;
        if (id == TLV_RESULT && len >= 4) return get16(v) == 0;
        p += 3u + len;
    }
    return 0;
}

static int bind_sim(int fd, int sim) {
    uint8_t p[4] = { 1, 1, 0, 0 };
    uint8_t r[128];
    size_t n = 0;
    p[3] = (uint8_t)(sim - 1);
    if (!qmi_exchange(fd, Q_MSG_BIND, p, 4, r, sizeof(r), &n)) return 0;
    return parse_result_ok(r, n);
}

static int open_nas(int sim) {
    int fd = connect_qrtr(Q_NAS_SERVICE, 3);
    if (fd < 0) return -1;
    if (!bind_sim(fd, sim)) { close(fd); return -1; }
    return fd;
}

struct hw_bands {
    uint8_t legacy[8];
    uint8_t lte[32];
    uint8_t nr[64];
    int valid;
};

static void set_bit(uint8_t *mask, uint32_t band) {
    if (band < 1) return;
    uint32_t x = band - 1;
    mask[x / 8] |= (uint8_t)(1u << (x % 8));
}

static int has_bit(const uint8_t *mask, uint32_t band) {
    if (band < 1) return 0;
    uint32_t x = band - 1;
    return (mask[x / 8] & (uint8_t)(1u << (x % 8))) != 0;
}

/* DMS GET_BANDS：读取本机硬件支持的频段（只读，不需要绑定 SIM）。 */
static int query_hardware(struct hw_bands *hw) {
    memset(hw, 0, sizeof(*hw));
    int fd = connect_qrtr(Q_DMS_SERVICE, 3);
    if (fd < 0) return 0;
    uint8_t r[2048];
    size_t n = 0;
    int ok = qmi_exchange(fd, Q_DMS_GET_BANDS, NULL, 0, r, sizeof(r), &n);
    close(fd);
    if (!ok || !parse_result_ok(r, n)) return 0;
    size_t end = 7u + get16(r + 5);
    if (end > n) end = n;
    for (size_t p = 7; p + 3 <= end; ) {
        uint8_t id = r[p];
        uint16_t len = get16(r + p + 1);
        const uint8_t *v = r + p + 3;
        if (p + 3u + len > end) break;
        if (id == 0x01 && len >= 8) {
            memcpy(hw->legacy, v, 8);
        } else if (id == 0x10 && len >= 8) {
            memcpy(hw->lte, v, 8);
        } else if (id == 0x12 && len >= 2) {
            uint16_t count = get16(v);
            for (uint16_t i = 0; i < count && 2u + 2u * i + 1u < len; i++) {
                uint32_t b = get16(v + 2 + 2 * i);
                if (b >= 1 && b <= 256) set_bit(hw->lte, b);
            }
        } else if (id == 0x13 && len >= 2) {
            uint16_t count = get16(v);
            for (uint16_t i = 0; i < count && 2u + 2u * i + 1u < len; i++) {
                uint32_t b = get16(v + 2 + 2 * i);
                if (b >= 1 && b <= 512) set_bit(hw->nr, b);
            }
        }
        p += 3u + len;
    }
    hw->valid = 1;
    return 1;
}

struct qmi_state {
    uint16_t rat;
    uint8_t legacy[8];
    uint8_t lte[8];
    uint8_t extlte[32];
    uint8_t nrsa[64];
    uint8_t nrnsa[64];
    int nrmode; /* -1 unknown, 0 both, 1 nsa, 2 sa */
};

static int query_state(int fd, struct qmi_state *st) {
    memset(st, 0, sizeof(*st));
    st->nrmode = -1;
    uint8_t r[2048];
    size_t n = 0;
    if (!qmi_exchange(fd, Q_MSG_GET, NULL, 0, r, sizeof(r), &n) || !parse_result_ok(r, n)) return 0;
    size_t end = 7u + get16(r + 5);
    if (end > n) end = n;
    for (size_t p = 7; p + 3 <= end; ) {
        uint8_t id = r[p];
        uint16_t len = get16(r + p + 1);
        const uint8_t *v = r + p + 3;
        if (p + 3u + len > end) break;
        if (id == TLV_MODE && len >= 2) st->rat = get16(v);
        else if (id == TLV_LEGACY && len == 8) memcpy(st->legacy, v, 8);
        else if (id == TLV_LTE && len == 8) memcpy(st->lte, v, 8);
        else if (id == TLV_EXT_LTE_GET && len == 32) memcpy(st->extlte, v, 32);
        else if (id == TLV_NR_SA_GET && len == 64) memcpy(st->nrsa, v, 64);
        else if (id == TLV_NR_NSA_GET && len == 64) memcpy(st->nrnsa, v, 64);
        else if (id == TLV_NR_COMBINED && len == 4 && v[0] <= 2) st->nrmode = v[0];
        p += 3u + len;
    }
    return 1;
}

static void print_hex(const char *key, const uint8_t *p, size_t n) {
    printf("%s=", key);
    for (size_t i = 0; i < n; i++) printf("%02x", p[i]);
    printf("\n");
}

/* ── TLV 构造 ───────────────────────────────────────────────────────────── */

static size_t add_tlv(uint8_t *buf, size_t pos, uint8_t id, const uint8_t *v, uint16_t len) {
    buf[pos++] = id;
    put16(buf + pos, len);
    pos += 2;
    if (len > 0) memcpy(buf + pos, v, len);
    return pos + len;
}

/* 发送一条 SET（附带 duration=1），返回 1 成功 / 0 被拒绝或无响应。 */
static int send_set(int fd, const uint8_t *pl, uint16_t plen, uint16_t *out_res, uint16_t *out_err) {
    uint8_t r[256];
    size_t n = 0;
    if (!qmi_exchange(fd, Q_MSG_SET, pl, plen, r, sizeof(r), &n)) return 0;
    if (!parse_result_ok(r, n)) return 0;
    if (out_res) *out_res = 0;
    if (out_err) *out_err = 0;
    return 1;
}

static int send_lte_mask(int fd, const uint8_t *low8, const uint8_t *ext32, int has_high) {
    uint8_t pl[64];
    uint8_t dur = 1;
    size_t pos = 0;
    pos = add_tlv(pl, pos, TLV_DURATION, &dur, 1);
    if (has_high) pos = add_tlv(pl, pos, TLV_EXT_LTE_SET, ext32, 32);
    else pos = add_tlv(pl, pos, TLV_LTE, low8, 8);
    return send_set(fd, pl, (uint16_t)pos, NULL, NULL);
}

static int send_nr_mask(int fd, const uint8_t *mask, int *combined_rejected) {
    uint8_t pl[96];
    uint8_t dur = 1;
    size_t pos;
    if (combined_rejected) *combined_rejected = 0;
    /* 合并掩码 TLV（旧固件唯一支持，如 SM8250；新固件也接受，保留原行为） */
    pos = 0;
    pos = add_tlv(pl, pos, TLV_DURATION, &dur, 1);
    pos = add_tlv(pl, pos, TLV_NR_COMBINED, mask, 64);
    int ok_combined = send_set(fd, pl, (uint16_t)pos, NULL, NULL);
    if (!ok_combined && combined_rejected) *combined_rejected = 1;
    /* SA / NSA 独立掩码（新固件；旧固件会以 INVALID_ARG 拒绝，不致命） */
    pos = 0;
    pos = add_tlv(pl, pos, TLV_DURATION, &dur, 1);
    pos = add_tlv(pl, pos, TLV_NR_SA_SET, mask, 64);
    int ok_sa = send_set(fd, pl, (uint16_t)pos, NULL, NULL);
    int ok_nsa = 0;
    if (ok_sa) {
        pos = 0;
        pos = add_tlv(pl, pos, TLV_DURATION, &dur, 1);
        pos = add_tlv(pl, pos, TLV_NR_NSA_SET, mask, 64);
        ok_nsa = send_set(fd, pl, (uint16_t)pos, NULL, NULL);
    }
    if (ok_sa && ok_nsa) return 1;
    /* 旧固件路径：独立掩码不被支持，但合并掩码已成功写入（由 App 回读复核确认） */
    if (ok_combined) return 1;
    return 0;
}

/* ── 参数解析 ───────────────────────────────────────────────────────────── */

static int parse_band_list(const char *s, int *out, int cap, int max_band) {
    if (!s || strcmp(s, "-") == 0 || *s == 0) return 0;
    int count = 0;
    const char *p = s;
    while (*p) {
        while (*p == ',' || *p == ' ') p++;
        if (!*p) break;
        char *end = NULL;
        long v = strtol(p, &end, 10);
        if (end == p || v < 1 || v > max_band || count >= cap) return -1;
        out[count++] = (int)v;
        p = end;
    }
    return count;
}

static int parse_sim(const char *s) {
    int sim = s ? atoi(s) : 1;
    return (sim == 2) ? 2 : 1;
}

/* ── 子命令 ─────────────────────────────────────────────────────────────── */

static int cmd_get(int sim) {
    int fd = open_nas(sim);
    if (fd < 0) { printf("ERR=nas_open sim=%d\n", sim); return 1; }
    struct qmi_state st;
    int ok = query_state(fd, &st);
    close(fd);
    if (!ok) { printf("ERR=state_query\n"); return 1; }
    print_hex("RAT", (const uint8_t *)&(uint16_t){ st.rat }, 2);
    print_hex("LEGACY", st.legacy, 8);
    print_hex("LTE", st.lte, 8);
    print_hex("EXTLTE", st.extlte, 32);
    print_hex("NRSA", st.nrsa, 64);
    print_hex("NRNSA", st.nrnsa, 64);
    printf("NRMODE=%d\n", st.nrmode);
    printf("OK\n");
    return 0;
}

static int cmd_hardware(void) {
    struct hw_bands hw;
    if (!query_hardware(&hw)) { printf("ERR=hardware_query\n"); return 1; }
    print_hex("HWLEGACY", hw.legacy, 8);
    print_hex("HWLTE", hw.lte, 32);
    print_hex("HWNR", hw.nr, 64);
    printf("OK\n");
    return 0;
}

static int cmd_set(int sim, const char *lte_arg, const char *nr_arg) {
    int lte[256], nr[256];
    int nl = parse_band_list(lte_arg, lte, 256, 256);
    int nn = parse_band_list(nr_arg, nr, 256, 512);
    if (nl < 0) { printf("ERR=invalid_lte\n"); return 1; }
    if (nn < 0) { printf("ERR=invalid_nr\n"); return 1; }
    if (nl == 0 && nn == 0) { printf("ERR=empty_target\n"); return 1; }

    struct hw_bands hw;
    if (!query_hardware(&hw)) { printf("ERR=hardware_query\n"); return 1; }

    int fd = open_nas(sim);
    if (fd < 0) { printf("ERR=nas_open sim=%d\n", sim); return 1; }

    if (nl > 0) {
        uint8_t low[8], ext[32];
        memset(low, 0, sizeof(low));
        memset(ext, 0, sizeof(ext));
        int has_high = 0;
        int bad = 0;
        for (int i = 0; i < nl; i++) {
            if (!has_bit(hw.lte, (uint32_t)lte[i])) { bad = 1; break; }
            set_bit(ext, (uint32_t)lte[i]);
            if (lte[i] <= 64) set_bit(low, (uint32_t)lte[i]);
            else has_high = 1;
        }
        if (bad) {
            printf("ERR=unsupported_lte\n");
            close(fd);
            return 1;
        }
        if (!send_lte_mask(fd, low, ext, has_high)) {
            printf("ERR=lte_set_failed\n");
            close(fd);
            return 1;
        }
    }

    if (nn > 0) {
        uint8_t mask[64];
        memset(mask, 0, sizeof(mask));
        int bad = 0;
        for (int i = 0; i < nn; i++) {
            if (!has_bit(hw.nr, (uint32_t)nr[i])) { bad = 1; break; }
            set_bit(mask, (uint32_t)nr[i]);
        }
        if (bad) {
            printf("ERR=unsupported_nr\n");
            close(fd);
            return 1;
        }
        int combined_rejected = 0;
        if (!send_nr_mask(fd, mask, &combined_rejected)) {
            printf("ERR=nr_set_failed\n");
            close(fd);
            return 1;
        }
        if (combined_rejected) printf("WARN=combined_nr_rejected\n");
    }

    close(fd);
    printf("SIM=%d\n", sim);
    printf("WROTE=%s%s%s\n", nl > 0 ? "lte" : "", (nl > 0 && nn > 0) ? "," : "", nn > 0 ? "nr" : "");
    printf("OK\n");
    return 0;
}

static int cmd_reset(int sim) {
    struct hw_bands hw;
    if (!query_hardware(&hw)) { printf("ERR=hardware_query\n"); return 1; }
    int fd = open_nas(sim);
    if (fd < 0) { printf("ERR=nas_open sim=%d\n", sim); return 1; }

    /* GSM/WCDMA 合并掩码 → 硬件支持集合 */
    uint8_t pl[64];
    uint8_t dur = 1;
    size_t pos = 0;
    pos = add_tlv(pl, pos, TLV_DURATION, &dur, 1);
    pos = add_tlv(pl, pos, TLV_LEGACY, hw.legacy, 8);
    if (!send_set(fd, pl, (uint16_t)pos, NULL, NULL)) {
        printf("ERR=legacy_reset_failed\n");
        close(fd);
        return 1;
    }

    /* LTE：有 >64 频段时用 32 字节扩展掩码，否则用低 8 字节 */
    int has_high = 0;
    for (int i = 8; i < 32; i++) if (hw.lte[i]) { has_high = 1; break; }
    if (!send_lte_mask(fd, hw.lte, hw.lte, has_high)) {
        printf("ERR=lte_reset_failed\n");
        close(fd);
        return 1;
    }

    int combined_rejected = 0;
    if (!send_nr_mask(fd, hw.nr, &combined_rejected)) {
        printf("ERR=nr_reset_failed\n");
        close(fd);
        return 1;
    }
    if (combined_rejected) printf("WARN=combined_nr_rejected\n");
    close(fd);
    printf("SIM=%d\n", sim);
    printf("OK\n");
    return 0;
}

static void usage(void) {
    printf("usage: qcom-nas-ctl get|hardware|reset [sim]\n");
    printf("       qcom-nas-ctl set <sim> <lte_csv|-> <nr_csv|->\n");
}

int main(int argc, char **argv) {
    if (argc < 2) { usage(); return 2; }
    const char *cmd = argv[1];
    if (strcmp(cmd, "get") == 0) return cmd_get(parse_sim(argc > 2 ? argv[2] : NULL));
    if (strcmp(cmd, "hardware") == 0) return cmd_hardware();
    if (strcmp(cmd, "reset") == 0) return cmd_reset(parse_sim(argc > 2 ? argv[2] : NULL));
    if (strcmp(cmd, "set") == 0) {
        if (argc < 5) { usage(); return 2; }
        return cmd_set(parse_sim(argv[2]), argv[3], argv[4]);
    }
    usage();
    return 2;
}
