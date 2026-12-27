#include "nullroute_core.hpp"

#include <algorithm>
#include <array>
#include <cstring>

namespace nullroute {

namespace {
constexpr uint8_t kContentHandshake = 22;
constexpr uint8_t kHandshakeClientHello = 1;
constexpr uint16_t kExtServerName = 0x0000;
constexpr uint16_t kExtEch = 0xfe0d;
constexpr size_t kMaxHello = 16 * 1024;

inline uint16_t u16(const uint8_t* b, size_t i) {
    return static_cast<uint16_t>((static_cast<uint16_t>(b[i]) << 8) | b[i + 1]);
}

inline uint32_t u32(const uint8_t* b, size_t i) {
    return (static_cast<uint32_t>(b[i]) << 24) |
           (static_cast<uint32_t>(b[i + 1]) << 16) |
           (static_cast<uint32_t>(b[i + 2]) << 8) |
           static_cast<uint32_t>(b[i + 3]);
}

std::string parse_sni_extension(const uint8_t* h, size_t start, size_t end) {
    if (start + 2 > end) return {};
    size_t p = start + 2;
    size_t list_end = std::min(end, p + static_cast<size_t>(u16(h, start)));
    while (p + 3 <= list_end) {
        uint8_t type = h[p];
        size_t l = u16(h, p + 1);
        if (p + 3 + l > list_end) return {};
        if (type == 0) {
            return std::string(reinterpret_cast<const char*>(h + p + 3), l);
        }
        p += 3 + l;
    }
    return {};
}

SniResult parse_client_hello(const uint8_t* h, size_t end) {
    size_t p = 4 + 2 + 32;  // header, legacy_version, random
    if (p + 1 > end) return {SniStatus::None, {}, false};
    p += 1 + h[p];  // session id
    if (p + 2 > end) return {SniStatus::None, {}, false};
    p += 2 + u16(h, p);  // cipher suites
    if (p + 1 > end) return {SniStatus::None, {}, false};
    p += 1 + h[p];  // compression methods
    if (p + 2 > end) return {SniStatus::None, {}, false};
    size_t ext_end = p + 2 + u16(h, p);
    if (ext_end > end) return {SniStatus::None, {}, false};
    p += 2;

    std::string host;
    bool ech = false;
    while (p + 4 <= ext_end) {
        uint16_t type = u16(h, p);
        size_t l = u16(h, p + 2);
        size_t body = p + 4;
        if (body + l > ext_end) return {SniStatus::None, {}, false};
        if (type == kExtEch) {
            ech = true;
        } else if (type == kExtServerName) {
            host = parse_sni_extension(h, body, body + l);
        }
        p = body + l;
    }
    if (host.empty()) return {SniStatus::None, {}, false};
    return {SniStatus::Found, std::move(host), ech};
}
}  // namespace

int rfc1071_checksum(const uint8_t* data, size_t data_len,
                     size_t off, size_t len, uint64_t initial) {
    if (!data || off > data_len || len > data_len - off) return 0;
    uint64_t sum = initial;
    size_t i = off;
    size_t end = off + len;
    while (i + 1 < end) {
        sum += static_cast<uint64_t>((static_cast<uint16_t>(data[i]) << 8) | data[i + 1]);
        i += 2;
    }
    if (i < end) {
        sum += static_cast<uint64_t>(static_cast<uint16_t>(data[i]) << 8);
    }
    while ((sum >> 16) != 0) {
        sum = (sum & 0xffffu) + (sum >> 16);
    }
    return static_cast<int>((~sum) & 0xffffu);
}

SniResult tls_parse_sni(const uint8_t* data, size_t len) {
    if (len < 1 || !data) return {SniStatus::NeedMore, {}, false};
    if (data[0] != kContentHandshake) return {SniStatus::None, {}, false};
    if (len >= 2 && data[1] != 3) return {SniStatus::None, {}, false};

    std::vector<uint8_t> hs;
    size_t pos = 0;
    int64_t need = -1;
    while (true) {
        if (pos + 5 > len) return {SniStatus::NeedMore, {}, false};
        if (data[pos] != kContentHandshake) return {SniStatus::None, {}, false};
        size_t rec_len = u16(data, pos + 3);
        if (rec_len == 0 || rec_len > 16384 + 256) return {SniStatus::None, {}, false};
        if (pos + 5 + rec_len > len) {
            if (pos + 5 + rec_len > kMaxHello + 20) return {SniStatus::None, {}, false};
            return {SniStatus::NeedMore, {}, false};
        }
        hs.insert(hs.end(), data + pos + 5, data + pos + 5 + rec_len);
        pos += 5 + rec_len;
        if (need < 0 && hs.size() >= 4) {
            if (hs[0] != kHandshakeClientHello) return {SniStatus::None, {}, false};
            need = 4 + ((static_cast<int64_t>(hs[1]) << 16) | u16(hs.data(), 2));
            if (static_cast<size_t>(need) > kMaxHello) return {SniStatus::None, {}, false};
        }
        if (need >= 0 && hs.size() >= static_cast<size_t>(need)) {
            return parse_client_hello(hs.data(), static_cast<size_t>(need));
        }
    }
}

bool dga_score(const char* alphabet, size_t alpha_len,
               const double* flat_table, size_t table_len,
               const char* label, size_t label_len,
               double* out_score) {
    if (!alphabet || !flat_table || !label || !out_score) return false;
    size_t stride = alpha_len + 1;
    if (table_len < stride * stride || label_len == 0) return false;

    std::array<int16_t, 256> lut;
    lut.fill(-1);
    for (size_t i = 0; i < alpha_len; ++i) {
        auto c = static_cast<unsigned char>(alphabet[i]);
        if (lut[c] < 0) lut[c] = static_cast<int16_t>(i);
    }

    double sum = 0.0;
    size_t prev_row = 0;  // '^'
    for (size_t i = 0; i < label_len; ++i) {
        int16_t col = lut[static_cast<unsigned char>(label[i])];
        if (col < 0) return false;
        sum += flat_table[prev_row * stride + static_cast<size_t>(col)];
        prev_row = static_cast<size_t>(col) + 1;
    }
    sum += flat_table[prev_row * stride + alpha_len];  // '$'
    *out_score = sum / static_cast<double>(label_len + 1);
    return true;
}

bool prefix_set_decode(const uint8_t* blob, size_t len,
                       std::vector<int32_t>* out_sorted) {
    if (!blob || !out_sorted || len < 13) return false;
    if (std::memcmp(blob, "NRP1", 4) != 0) return false;

    uint32_t count = u32(blob, 4);
    uint8_t k = blob[8];
    if (k > 31) return false;
    if (count > len * 8) return false;

    out_sorted->clear();
    out_sorted->reserve(count);
    if (count == 0) return true;

    uint64_t cur = u32(blob, 9);
    out_sorted->push_back(static_cast<int32_t>(static_cast<uint32_t>(cur) ^ 0x80000000u));

    uint64_t pos = 13ULL * 8ULL;
    uint64_t total = static_cast<uint64_t>(len) * 8ULL;
    auto read_bit = [&]() -> int {
        if (pos >= total) return -1;
        int b = (blob[pos >> 3] >> (7 - (pos & 7))) & 1;
        ++pos;
        return b;
    };

    for (uint32_t i = 1; i < count; ++i) {
        uint64_t q = 0;
        int b;
        while ((b = read_bit()) == 1) ++q;
        if (b < 0) return false;
        uint64_t r = 0;
        for (uint8_t j = 0; j < k; ++j) {
            b = read_bit();
            if (b < 0) return false;
            r = (r << 1) | static_cast<uint64_t>(b);
        }
        cur += (q << k) | r;
        if (cur > 0xffffffffULL) return false;
        out_sorted->push_back(static_cast<int32_t>(static_cast<uint32_t>(cur) ^ 0x80000000u));
    }
    return true;
}

bool prefix_set_contains(const int32_t* sorted, size_t count, int32_t prefix) {
    if (!sorted || count == 0) return false;
    int32_t target = static_cast<int32_t>(static_cast<uint32_t>(prefix) ^ 0x80000000u);
    size_t lo = 0;
    size_t hi = count;
    while (lo < hi) {
        size_t mid = lo + (hi - lo) / 2;
        int32_t val = sorted[mid];
        if (val < target) lo = mid + 1;
        else if (val > target) hi = mid;
        else return true;
    }
    return false;
}

}  // namespace nullroute
