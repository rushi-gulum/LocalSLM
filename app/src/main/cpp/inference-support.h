#pragma once
#include <algorithm>
#include <cstdint>
#include <string>
#include <vector>

namespace localslm {
inline std::string utf8(const std::u16string & input) {
    std::string out;
    for (size_t i = 0; i < input.size(); ++i) {
        uint32_t cp = input[i];
        if (cp >= 0xd800 && cp <= 0xdbff) {
            if (i + 1 < input.size() && input[i + 1] >= 0xdc00 && input[i + 1] <= 0xdfff) {
                cp = 0x10000 + ((cp - 0xd800) << 10) + (input[++i] - 0xdc00);
            } else cp = 0xfffd;
        } else if (cp >= 0xdc00 && cp <= 0xdfff) cp = 0xfffd;
        if (cp < 0x80) out.push_back(static_cast<char>(cp));
        else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xc0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 63)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xe0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 63)));
            out.push_back(static_cast<char>(0x80 | (cp & 63)));
        } else {
            out.push_back(static_cast<char>(0xf0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 63)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 63)));
            out.push_back(static_cast<char>(0x80 | (cp & 63)));
        }
    }
    return out;
}

// Token pieces can split a codepoint. Retain incomplete bytes across callbacks.
class Utf8Stream {
    std::string pending;
public:
    std::u16string append(const std::string & piece, bool finish = false) {
        pending += piece;
        std::u16string out;
        size_t i = 0;
        while (i < pending.size()) {
            const auto first = static_cast<uint8_t>(pending[i]);
            size_t count = first < 0x80 ? 1 : first >= 0xc2 && first <= 0xdf ? 2 :
                first >= 0xe0 && first <= 0xef ? 3 : first >= 0xf0 && first <= 0xf4 ? 4 : 0;
            if (!count) { out.push_back(0xfffd); ++i; continue; }
            if (i + count > pending.size()) {
                if (!finish) break;
                out.push_back(0xfffd); i = pending.size(); break;
            }
            uint32_t cp = first & (count == 1 ? 0x7f : count == 2 ? 0x1f : count == 3 ? 0xf : 7);
            bool valid = true;
            for (size_t j = 1; j < count; ++j) {
                const auto next = static_cast<uint8_t>(pending[i + j]);
                if ((next & 0xc0) != 0x80) { valid = false; break; }
                cp = (cp << 6) | (next & 63);
            }
            if (!valid || (count == 2 && cp < 0x80) || (count == 3 && cp < 0x800) ||
                (count == 4 && cp < 0x10000) || cp > 0x10ffff || (cp >= 0xd800 && cp <= 0xdfff)) {
                out.push_back(0xfffd); ++i; continue;
            }
            if (cp <= 0xffff) out.push_back(static_cast<char16_t>(cp));
            else {
                cp -= 0x10000;
                out.push_back(static_cast<char16_t>(0xd800 | (cp >> 10)));
                out.push_back(static_cast<char16_t>(0xdc00 | (cp & 1023)));
            }
            i += count;
        }
        pending.erase(0, i);
        return out;
    }
};

template<class Token>
size_t reusablePrefix(const std::vector<Token> & cached, const std::vector<Token> & prompt,
                      bool sameScope) {
    if (!sameScope || prompt.empty()) return 0;
    size_t common = 0;
    // Re-evaluate the last prompt token even for identical prompts to refresh logits.
    while (common < cached.size() && common + 1 < prompt.size() && cached[common] == prompt[common]) ++common;
    return common;
}

template<class Token>
bool repeatedSuffix(const std::vector<Token> & tokens) {
    const size_t n = tokens.size();
    if (n >= 8 && std::all_of(tokens.end() - 8, tokens.end(), [&](Token t) { return t == tokens.back(); })) return true;
    for (size_t width = 4; width <= 32 && width * 4 <= n; ++width) {
        bool repeated = true;
        for (size_t i = n - width * 4; i < n - width; ++i) {
            if (tokens[i] != tokens[i + width]) { repeated = false; break; }
        }
        if (repeated) return true;
    }
    return false;
}
}
