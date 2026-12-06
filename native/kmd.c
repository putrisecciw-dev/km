#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <math.h>
#include <signal.h>
#include <time.h>
#include <poll.h>
#include <sys/ioctl.h>
#include <linux/input.h>

#define NSLOT      64
#define TID_BASE   1000
#define TID_SPAN   100
#define MAXBTN     24
#define MAXDEV     32

enum { T_TAP = 0, T_HOLD = 1, T_AIM = 2 };

struct __attribute__((packed)) btn {
    uint16_t key;
    uint8_t  type;
    uint8_t  finger;
    float    nx, ny, r;
};

struct __attribute__((packed)) profhdr {
    uint16_t n;
    float    sens;
    float    accel;
    uint32_t w;
};

static struct btn prof[MAXBTN];
static int   nprof;
static float sens = 1.0f, accel = 0.30f;

struct slot {
    int       tracking;   /* -1 = bebas */
    int       btn;        /* index tombol, -1 = bukan milik kita */
    int       stolen;     /* jari asli merebut slot ini */
    double    bx, by;
    float     base_p, amp;
    long long next;
};

static struct slot slots[NSLOT];
static int    real_tid[NSLOT];
static float  real_x[NSLOT], real_y[NSLOT];

static int  tfd_r = -1, tfd_w = -1, kfd = -1, mfd = -1;
static int  maxx, maxy, maxp, maxs, maxslot = 9, scrw = 1080;
static int  tidc, cur_slot, running = 1, grabbing = 1;
static float aimx, aimy, afx, afy;
static int  aim_active = -1;

/* ---------------- util ---------------- */
static void msleep(long ms) {
    struct timespec t = { ms / 1000, (ms % 1000) * 1000000L };
    nanosleep(&t, NULL);
}
static long long now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000LL;
}
static float gauss(void) {
    double u1 = (rand() + 1.0) / ((double)RAND_MAX + 2.0);
    double u2 = (rand() + 1.0) / ((double)RAND_MAX + 2.0);
    return (float)(sqrt(-2.0 * log(u1)) * cos(6.28318530718 * u2));
}
static long react(long base) {
    long v = (long)(base * exp(gauss() * 0.45f));
    if (v < 5) v = 5;
    if (v > base * 4) v = base * 4;
    return v;
}
static int clampi(int v, int lo, int hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

/* ---------------- tulis event ---------------- */
static void ev(int type, int code, int val) {
    struct input_event e;
    memset(&e, 0, sizeof e);
    clock_gettime(CLOCK_MONOTONIC, &e.time);
    e.type = type; e.code = code; e.value = val;
    if (write(tfd_w, &e, sizeof e) < 0) { }
}
static void syn(void)          { ev(EV_SYN, SYN_REPORT, 0); }
static void sl(int s)          { ev(EV_ABS, ABS_MT_SLOT, s); }
static void posv(int x, int y) { ev(EV_ABS, ABS_MT_POSITION_X, x);
                                 ev(EV_ABS, ABS_MT_POSITION_Y, y); }
static void presv(int p)       { if (maxp) ev(EV_ABS, ABS_MT_PRESSURE, clampi(p, 1, maxp)); }
static void sizev(int s)       { if (maxs) ev(EV_ABS, ABS_MT_TOUCH_MAJOR, clampi(s, 1, maxs)); }
static void status(uint8_t op, uint8_t idx) {
    uint8_t f[2] = { op, idx };
    if (write(1, f, 2) < 0) { }
}

/* ---------------- slot ---------------- */
static int alloc_slot(void) {
    for (int s = maxslot; s > maxslot / 2; s--) {
        if (real_tid[s] >= 0) continue;
        if (slots[s].tracking >= 0) continue;
        return s;
    }
    return -1;
}

/* ---------------- tekan ---------------- */
static void press(int bi) {
    struct btn *b = &prof[bi];
    if (b->type != T_AIM) {
        for (int s = 0; s < NSLOT; s++)
            if (slots[s].btn == bi) return;
    }

    int s = alloc_slot();
    if (s < 0) return;

    static const float fp[3] = { 0.85f, 0.60f, 0.55f };
    static const float fs[3] = { 1.25f, 0.85f, 0.90f };

    int x = clampi((int)(b->nx * maxx) + (int)(gauss() * b->r * maxx * 0.02f), 1, maxx - 1);
    int y = clampi((int)(b->ny * maxy) + (int)(gauss() * b->r * maxy * 0.02f), 1, maxy - 1);

    float bp = fp[b->finger % 3];
    int full = (int)(bp * maxp);

    slots[s].tracking = TID_BASE + (tidc++ % TID_SPAN);
    slots[s].btn      = bi;
    slots[s].stolen   = 0;
    slots[s].bx = x;
    slots[s].by = y;
    slots[s].base_p = bp;
    slots[s].amp = 0.6f + b->finger * 0.5f;

    sl(s);
    ev(EV_ABS, ABS_MT_TRACKING_ID, slots[s].tracking);
    posv(x, y);
    sizev((int)(maxs * fs[b->finger % 3] * 0.8f));

    presv((int)(full * 0.22f)); syn();
    msleep(3 + rand() % 4);
    presv((int)(full * 0.55f)); syn();
    msleep(2 + rand() % 3);
    presv((int)(full * 1.03f)); syn();

    slots[s].next = now_ms() + 40 + rand() % 25;
    status('D', (uint8_t)bi);
}

/* ---------------- tahan: tremor ---------------- */
static void tick(int s) {
    struct slot *st = &slots[s];
    if (st->tracking < 0 || st->btn < 0 || st->stolen) return;

    long long t = now_ms();
    float tx = sinf((float)t / 21.0f) * st->amp * 0.55f + gauss() * st->amp * 0.5f;
    float ty = cosf((float)t / 34.0f) * st->amp * 0.40f + gauss() * st->amp * 0.4f;

    sl(s);
    posv(clampi((int)(st->bx + tx), 1, maxx - 1),
         clampi((int)(st->by + ty), 1, maxy - 1));
    presv((int)(maxp * st->base_p * (0.93f + (rand() % 130) / 1000.0f)));
    syn();
    st->next = t + 30 + rand() % 30;
}

/* ---------------- lepas ---------------- */
static void release(int s) {
    struct slot *st = &slots[s];
    if (st->tracking < 0) return;
    int full = (int)(st->base_p * maxp);

    sl(s);
    presv((int)(full * 0.62f)); syn();
    msleep(3 + rand() % 3);
    presv((int)(full * 0.24f)); syn();
    msleep(2 + rand() % 3);

    sl(s);
    ev(EV_ABS, ABS_MT_TRACKING_ID, -1);
    syn();

    if (st->btn >= 0) status('U', (uint8_t)st->btn);
    st->tracking = -1;
    st->btn = -1;
    st->stolen = 0;
}

/* ---------------- perbaiki slot yang direbut jari asli ---------------- */
static void fix_steal(int s) {
    int tid = real_tid[s];
    int bi  = slots[s].btn;

    slots[s].stolen = 0;
    slots[s].tracking = -1;
    slots[s].btn = -1;

    if (tid >= 0) {
        sl(s);
        ev(EV_ABS, ABS_MT_TRACKING_ID, -1);
        syn();
        sl(s);
        ev(EV_ABS, ABS_MT_TRACKING_ID, tid);
        posv((int)real_x[s], (int)real_y[s]);
        syn();
    }
    if (bi >= 0) press(bi);
}

/* ---------------- aim (mouse REL) ---------------- */
static void aim_delta(int dx, int dy) {
    if (aim_active < 0) return;
    float f = 0.16f + accel;
    afx += dx * sens * f;
    afy += dy * sens * f;
    int ix = (int)afx, iy = (int)afy;
    if (!ix && !iy) return;
    afx -= ix; afy -= iy;
    aimx = clampi((int)(aimx + ix), 2, maxx - 2);
    aimy = clampi((int)(aimy + iy), 2, maxy - 2);

    int s = aim_active;
    sl(s);
    posv((int)aimx, (int)aimy);
    presv((int)(maxp * 0.55f * (0.95f + (rand() % 100) / 1000.0f)));
    syn();
}

/* ---------------- handler input ---------------- */
static void touch_event(const struct input_event *e) {
    if (e->type != EV_ABS) return;

    if (e->code == ABS_MT_SLOT) {
        if (e->value >= 0 && e->value < NSLOT) cur_slot = e->value;
        return;
    }
    if (e->code == ABS_MT_TRACKING_ID) {
        int v = e->value;
        if (v >= TID_BASE) return;                  /* gema milik kita */
        if (v >= 0) {
            real_tid[cur_slot] = v;
            real_x[cur_slot] = 0;
            real_y[cur_slot] = 0;
            if (slots[cur_slot].tracking >= 0 && !slots[cur_slot].stolen)
                slots[cur_slot].stolen = 1;
        } else {
            real_tid[cur_slot] = -1;
        }
        return;
    }
    if (real_tid[cur_slot] >= 0) {
        if (e->code == ABS_MT_POSITION_X) real_x[cur_slot] = (float)e->value;
        if (e->code == ABS_MT_POSITION_Y) real_y[cur_slot] = (float)e->value;
    }
}

static void key_event(const struct input_event *e) {
    if (e->type == EV_REL) {
        if (e->code == REL_X) aim_delta(e->value, 0);
        if (e->code == REL_Y) aim_delta(0, e->value);
        return;
    }
    if (e->type != EV_KEY || e->value == 2) return;

    for (int i = 0; i < nprof; i++) {
        if (prof[i].key != e->code) continue;

        if (e->value == 1) {
            if (prof[i].type == T_AIM) {
                if (aim_active >= 0) return;
                int s = alloc_slot();
                if (s < 0) return;
                aim_active = s;
                slots[s].tracking = TID_BASE + (tidc++ % TID_SPAN);
                slots[s].btn = i;
                slots[s].base_p = 0.55f;
                slots[s].amp = 0.9f;
                aimx = prof[i].nx * maxx;
                aimy = prof[i].ny * maxy;
                afx = afy = 0;
                sl(s);
                ev(EV_ABS, ABS_MT_TRACKING_ID, slots[s].tracking);
                posv((int)aimx, (int)aimy);
                sizev(maxs / 2);
                presv((int)(maxp * 0.40f)); syn();
                msleep(3);
                presv((int)(maxp * 0.55f)); syn();
                status('D', (uint8_t)i);
            } else if (prof[i].type == T_HOLD) {
                press(i);
            } else {
                msleep(react(30));
                press(i);
            }
        } else {
            if (prof[i].type == T_AIM) {
                if (aim_active >= 0) { release(aim_active); aim_active = -1; }
            } else {
                msleep(react(40));
                for (int s = 0; s < NSLOT; s++)
                    if (slots[s].btn == i && !slots[s].stolen) release(s);
            }
        }
        return;
    }
}

static void drain(int fd, int is_touch) {
    struct input_event e;
    while (read(fd, &e, sizeof e) == (ssize_t)sizeof e) {
        if (is_touch) touch_event(&e);
        else          key_event(&e);
    }
}

/* ---------------- discovery ---------------- */
static int try_touch(const char *path) {
    int fd = open(path, O_RDONLY | O_NONBLOCK);
    if (fd < 0) return -1;

    unsigned long bits[(ABS_MAX / 8) + 2];
    memset(bits, 0, sizeof bits);
    if (ioctl(fd, EVIOCGBIT(EV_ABS, sizeof bits), bits) < 0) { close(fd); return -1; }
    if (!(bits[ABS_MT_POSITION_X / 8] & (1 << (ABS_MT_POSITION_X % 8)))) { close(fd); return -1; }

    struct input_absinfo ai;
    if (ioctl(fd, EVIOCGABS(ABS_MT_POSITION_X), &ai) < 0) { close(fd); return -1; }
    maxx = ai.maximum;
    if (ioctl(fd, EVIOCGABS(ABS_MT_POSITION_Y), &ai) < 0) { close(fd); return -1; }
    maxy = ai.maximum;
    maxp = (ioctl(fd, EVIOCGABS(ABS_MT_PRESSURE), &ai) == 0) ? ai.maximum : 0;
    maxs = (ioctl(fd, EVIOCGABS(ABS_MT_TOUCH_MAJOR), &ai) == 0) ? ai.maximum : 0;
    if (ioctl(fd, EVIOCGABS(ABS_MT_SLOT), &ai) == 0 && ai.maximum > 0) maxslot = ai.maximum;
    if (maxslot > NSLOT - 1) maxslot = NSLOT - 1;

    tfd_w = open(path, O_WRONLY);
    if (tfd_w < 0) { close(fd); return -1; }
    tfd_r = fd;
    return 0;
}

static int try_keyboard(const char *path) {
    int fd = open(path, O_RDONLY | O_NONBLOCK);
    if (fd < 0) return -1;
    unsigned long kb[(KEY_MAX / 8) + 2];
    memset(kb, 0, sizeof kb);
    if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof kb), kb) < 0) { close(fd); return -1; }
    if (!(kb[KEY_A / 8] & (1 << (KEY_A % 8)))) { close(fd); return -1; }
    if (grabbing && ioctl(fd, EVIOCGRAB, 1) < 0) { close(fd); return -1; }
    return fd;
}

static int try_mouse(const char *path) {
    int fd = open(path, O_RDONLY | O_NONBLOCK);
    if (fd < 0) return -1;
    unsigned long rb[(REL_MAX / 8) + 2];
    memset(rb, 0, sizeof rb);
    if (ioctl(fd, EVIOCGBIT(EV_REL, sizeof rb), rb) < 0) { close(fd); return -1; }
    if (!(rb[REL_X / 8] & (1 << (REL_X % 8)))) { close(fd); return -1; }
    if (grabbing) ioctl(fd, EVIOCGRAB, 1);
    return fd;
}

static void discover(void) {
    for (int i = 0; i < NSLOT; i++) { slots[i].tracking = -1; slots[i].btn = -1; real_tid[i] = -1; }
    char p[64];
    for (int i = 0; i < MAXDEV && tfd_r < 0; i++) {
        snprintf(p, sizeof p, "/dev/input/event%d", i);
        try_touch(p);
    }
    for (int i = 0; i < MAXDEV && kfd < 0; i++) {
        snprintf(p, sizeof p, "/dev/input/event%d", i);
        kfd = try_keyboard(p);
    }
    for (int i = 0; i < MAXDEV && mfd < 0; i++) {
        snprintf(p, sizeof p, "/dev/input/event%d", i);
        mfd = try_mouse(p);
    }
}

/* ---------------- perintah dari app ---------------- */
static void read_cmd(void) {
    uint8_t op;
    if (read(0, &op, 1) != 1) { running = 0; return; }
    if (op == 'P') {
        struct profhdr h;
        if (read(0, &h, sizeof h) != sizeof h) return;
        nprof = h.n > MAXBTN ? MAXBTN : h.n;
        sens = h.sens; accel = h.accel;
        if (h.w) scrw = (int)h.w;
        for (int i = 0; i < nprof; i++)
            if (read(0, &prof[i], sizeof prof[i]) != sizeof prof[i]) return;
    } else if (op == 'Q') {
        running = 0;
    } else if (op == 'U') {
        for (int s = 0; s < NSLOT; s++)
            if (slots[s].tracking >= 0 && !slots[s].stolen) release(s);
        aim_active = -1;
    }
}

int main(void) {
    signal(SIGPIPE, SIG_IGN);
    srand((unsigned)(now_ms() ^ (long long)getpid()));

    discover();
    if (tfd_r < 0 || tfd_w < 0) { status('E', 1); return 1; }
    if (kfd < 0) { status('E', 2); return 2; }

    status('R', 0);

    struct pollfd pfd[4];
    while (running) {
        long long t = now_ms(), nx = t + 40;
        for (int s = 0; s < NSLOT; s++)
            if (slots[s].tracking >= 0 && !slots[s].stolen && slots[s].next < nx)
                nx = slots[s].next;

        int n = 0;
        pfd[n].fd = 0;     pfd[n].events = POLLIN; n++;
        pfd[n].fd = tfd_r; pfd[n].events = POLLIN; n++;
        if (kfd >= 0) { pfd[n].fd = kfd; pfd[n].events = POLLIN; n++; }
        if (mfd >= 0) { pfd[n].fd = mfd; pfd[n].events = POLLIN; n++; }

        int r = poll(pfd, n, (int)(nx - t));
        if (r < 0 && errno != EINTR) break;

        if (pfd[0].revents & POLLIN) read_cmd();
        if (pfd[1].revents & POLLIN) drain(tfd_r, 1);
        for (int i = 2; i < n; i++)
            if (pfd[i].revents & POLLIN) drain(pfd[i].fd, 0);

        t = now_ms();
        for (int s = 0; s < NSLOT; s++) {
            if (slots[s].stolen) { fix_steal(s); continue; }
            if (slots[s].tracking >= 0 && slots[s].next <= t) tick(s);
        }
    }

    for (int s = 0; s < NSLOT; s++)
        if (slots[s].tracking >= 0) { slots[s].stolen = 0; release(s); }
    if (kfd >= 0) { ioctl(kfd, EVIOCGRAB, 0); close(kfd); }
    if (mfd >= 0) { ioctl(mfd, EVIOCGRAB, 0); close(mfd); }
    if (tfd_r >= 0) close(tfd_r);
    if (tfd_w >= 0) close(tfd_w);
    return 0;
}
