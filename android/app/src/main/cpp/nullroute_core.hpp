#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace nullroute {

enum class SniStatus {
    NeedMore = 0,
    None = 1,
    Found = 2,
};

struct SniResult {
    SniStatus status = SniStatus::None;
    std::string host;
    bool ech = false;
};

int rfc1071_checksum(const uint8_t* data, size_t data_len,
                     size_t off, size_t len, uint64_t initial);

SniResult tls_parse_sni(const uint8_t* data, size_t len);

// Returns true and writes mean log-likelihood to out_score if all label chars are in alphabet.
bool dga_score(const char* alphabet, size_t alpha_len,
               const double* flat_table, size_t table_len,
               const char* label, size_t label_len,
               double* out_score);

// Decodes NRP1 Golomb-Rice prefix set into sign-bit-flipped int32 array for unsigned binary search.
bool prefix_set_decode(const uint8_t* blob, size_t len,
                       std::vector<int32_t>* out_sorted);

bool prefix_set_contains(const int32_t* sorted, size_t count, int32_t prefix);

}  // namespace nullroute
