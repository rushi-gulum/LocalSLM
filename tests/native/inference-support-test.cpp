#include "../../app/src/main/cpp/inference-support.h"
#ifdef NDEBUG
#undef NDEBUG
#endif
#include <cassert>
#include <iostream>

int main() {
    std::u16string original = u"नमस्ते 😀 Łódź\n    code\t";
    original += u'\0'; original += u"end";
    const auto bytes = localslm::utf8(original);
    for (size_t split = 0; split <= bytes.size(); ++split) {
        localslm::Utf8Stream stream;
        auto result = stream.append(bytes.substr(0, split));
        result += stream.append(bytes.substr(split), true);
        assert(result == original);
    }
    localslm::Utf8Stream byteStream;
    std::u16string oneAtATime;
    for (char byte : bytes) oneAtATime += byteStream.append(std::string(1, byte));
    oneAtATime += byteStream.append("", true);
    assert(oneAtATime == original);
    localslm::Utf8Stream invalid;
    assert(invalid.append("\xc0\xaf", true) == u"\ufffd\ufffd");
    localslm::Utf8Stream incomplete;
    assert(incomplete.append("\xf0\x9f").empty());
    assert(incomplete.append("", true) == u"\ufffd");
    assert(localslm::utf8(std::u16string(1, 0xd800)) == "\xef\xbf\xbd");

    const std::vector<int> cached{1, 2, 3, 4, 5};
    assert(localslm::reusablePrefix(cached, std::vector<int>{1, 2, 3, 6}, true) == 3);
    assert(localslm::reusablePrefix(cached, std::vector<int>{1, 2, 3}, true) == 2);
    assert(localslm::reusablePrefix(cached, cached, true) == 4);
    assert(localslm::reusablePrefix(cached, cached, false) == 0);
    assert(localslm::reusablePrefix(cached, std::vector<int>{6, 2, 3}, true) == 0);
    assert(localslm::reusablePrefix(cached, std::vector<int>{1}, true) == 0);
    assert(localslm::reusablePrefix(cached, std::vector<int>{}, true) == 0);
    assert(!localslm::repeatedSuffix(std::vector<int>{1, 2, 3, 4, 5, 6, 7, 8}));
    assert(localslm::repeatedSuffix(std::vector<int>(8, 7)));
    assert(localslm::repeatedSuffix(std::vector<int>{1,2,3,4,1,2,3,4,1,2,3,4,1,2,3,4}));
    std::cout << "Native Unicode, prefix reuse, scope isolation and repetition tests passed\n";
}
