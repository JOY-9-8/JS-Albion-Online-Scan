const crypto = require('crypto');

const ORDER_TTL_MS = 15 * 60 * 1000;

class PaymentService {
  constructor(store) {
    this.store = store;
  }

  getPlans() {
    const cfg = this.store.getPaymentConfig();
    return {
      vip30: {
        id: 'vip30',
        name: 'VIP 30 Ngày (PC + Mobile)',
        days: 30,
        type: 'user',
        amount: Number(cfg.vip30Price || 99000)
      },
      vip90: {
        id: 'vip90',
        name: 'VIP 90 Ngày (Tiết kiệm)',
        days: 90,
        type: 'user',
        amount: Number(cfg.vip90Price || 249000)
      },
      guild30: {
        id: 'guild30',
        name: 'Bot Pro Guild (30 Ngày)',
        days: 30,
        type: 'guild',
        amount: Number(cfg.guild30Price || 199000)
      }
    };
  }

  getPublicInfo() {
    const cfg = this.store.getPaymentConfig();
    return {
      momoConfigured: Boolean(cfg.momoPhone),
      momoPhone: cfg.momoPhone || '',
      momoName: cfg.momoName || '',
      plans: Object.values(this.getPlans())
    };
  }

  generateOrderCode() {
    let code;
    do {
      code = 'JSAB' + crypto.randomBytes(3).toString('hex').toUpperCase();
    } while (this.store.getOrder(code));
    return code;
  }

  createOrder({ username, planId, discordGuildId = '' }) {
    const plans = this.getPlans();
    const plan = plans[planId];
    if (!plan) {
      return { status: 400, body: { ok: false, error: 'Gói dịch vụ không hợp lệ.' } };
    }
    if (plan.type === 'user') {
      const user = this.store.getUser(username);
      if (!user) {
        return { status: 404, body: { ok: false, error: 'Vui lòng đăng nhập hoặc đăng ký tài khoản trước khi thanh toán.' } };
      }
    } else if (plan.type === 'guild' && !String(discordGuildId || '').trim()) {
      return { status: 400, body: { ok: false, error: 'Vui lòng nhập Discord Guild ID cần kích hoạt Bot Pro.' } };
    }

    const cfg = this.store.getPaymentConfig();
    if (!cfg.momoPhone) {
      return {
        status: 503,
        body: { ok: false, error: 'Admin chưa cấu hình số ví MoMo nhận tiền (cài đặt trong trang /admin).' }
      };
    }

    const now = Date.now();
    const orderCode = this.generateOrderCode();
    const momoPayUrl = `https://nhantien.momo.vn/${encodeURIComponent(cfg.momoPhone)}/${plan.amount}`;
    const order = {
      orderCode,
      planId: plan.id,
      planName: plan.name,
      type: plan.type,
      days: plan.days,
      amount: plan.amount,
      username: String(username || '').trim(),
      discordGuildId: String(discordGuildId || '').trim(),
      momoPhone: cfg.momoPhone,
      momoName: cfg.momoName || '',
      momoPayUrl,
      status: 'pending', // pending | paid | cancelled
      createdAtMs: now,
      expiresAtMs: now + ORDER_TTL_MS,
      paidAtMs: 0,
      approvedBy: ''
    };
    this.store.setOrder(order);
    return { status: 201, body: { ok: true, order } };
  }

  getOrderStatus(orderCode) {
    const order = this.store.getOrder(orderCode);
    if (!order) return { status: 404, body: { ok: false, error: 'Không tìm thấy đơn hàng.' } };
    return { status: 200, body: { ok: true, order } };
  }

  approveOrder(orderCode, approvedBy = 'admin') {
    const order = this.store.getOrder(orderCode);
    if (!order) return { status: 404, body: { ok: false, error: 'Không tìm thấy đơn hàng.' } };
    if (order.status === 'paid') {
      return { status: 200, body: { ok: true, alreadyPaid: true, order } };
    }

    const now = Date.now();
    const addMs = Number(order.days || 30) * 86400_000;

    // Auto-issue a receipt/VIP key record for the customer
    let issuedKey = '';
    const p1 = crypto.randomBytes(2).toString('hex').toUpperCase();
    const p2 = crypto.randomBytes(2).toString('hex').toUpperCase();
    const p3 = crypto.randomBytes(2).toString('hex').toUpperCase();
    issuedKey = `JS-${order.days || 30}D-${p1}-${p2}-${p3}`;
    this.store.setKey({
      code: issuedKey,
      days: Number(order.days || 30),
      createdAtMs: now,
      createdBy: `auto:${approvedBy}`,
      redeemedBy: order.type === 'guild' ? `guild:${order.discordGuildId}` : order.username,
      redeemedAtMs: now
    });
    order.issuedKey = issuedKey;

    if (order.type === 'guild') {
      const gid = order.discordGuildId;
      const existing = this.store.getGuildSub(gid);
      const base = Math.max(now, Number(existing?.expiresAtMs || 0));
      this.store.setGuildSub({
        discordGuildId: gid,
        guildName: existing?.guildName || gid,
        active: true,
        expiresAtMs: base + addMs,
        createdAtMs: existing?.createdAtMs || now
      });
    } else {
      const user = this.store.getUser(order.username);
      if (!user) return { status: 404, body: { ok: false, error: 'Không tìm thấy tài khoản khách hàng.' } };
      const base = Math.max(now, Number(user.expiresAtMs || 0));
      user.expiresAtMs = base + addMs;
      user.isTrial = false;
      this.store.setUser(user);
    }

    order.status = 'paid';
    order.paidAtMs = now;
    order.approvedBy = approvedBy;
    this.store.setOrder(order);
    return { status: 200, body: { ok: true, order } };
  }

  cancelOrder(orderCode) {
    const order = this.store.getOrder(orderCode);
    if (!order) return { status: 404, body: { ok: false, error: 'Không tìm thấy đơn hàng.' } };
    if (order.status === 'paid') {
      return { status: 400, body: { ok: false, error: 'Đơn đã thanh toán, không thể hủy.' } };
    }
    order.status = 'cancelled';
    this.store.setOrder(order);
    return { status: 200, body: { ok: true, order } };
  }

  handleAutoWebhook(payload, suppliedSecret = '') {
    const cfg = this.store.getPaymentConfig();
    const expectedSecret = cfg.webhookSecret;
    const provided = String(suppliedSecret || payload?.secret || '').trim();
    if (!expectedSecret || provided !== expectedSecret) {
      return { status: 401, body: { ok: false, error: 'Sai webhook secret.' } };
    }

    // Support MoMo Business IPN, SePay/Casso, and Android Notification Forwarder formats
    const text = [
      payload?.orderId,
      payload?.orderCode,
      payload?.comment,
      payload?.description,
      payload?.content,
      payload?.text,
      payload?.message
    ].filter(Boolean).join(' ').toUpperCase();

    const m = text.match(/JSAB[A-Z0-9]{4,12}/);
    if (!m) {
      return { status: 200, body: { ok: true, ignored: 'no_order_code_found' } };
    }
    const orderCode = m[0];
    const order = this.store.getOrder(orderCode);
    if (!order) {
      return { status: 404, body: { ok: false, error: `Không tìm thấy đơn ${orderCode}.` } };
    }

    // Extract amount from numeric or formatted VND string (e.g. "99,000đ" -> 99000)
    let rawAmt = payload?.amount ?? payload?.transferAmount ?? payload?.transAmount;
    if (rawAmt === undefined && text) {
      const amtMatch = text.match(/(\d[\d.,]{3,})\s*(?:D|Đ|VND)/);
      if (amtMatch) rawAmt = Number(amtMatch[1].replace(/[.,]/g, ''));
    }
    const paidAmount = Number(String(rawAmt || 0).replace(/[^\d]/g, '')) || 0;
    if (paidAmount > 0 && paidAmount < order.amount) {
      return {
        status: 400,
        body: { ok: false, error: `Số tiền chuyển (${paidAmount}) nhỏ hơn giá gói (${order.amount}).` }
      };
    }

    return this.approveOrder(orderCode, 'momo_auto_webhook');
  }
}

module.exports = { PaymentService };
