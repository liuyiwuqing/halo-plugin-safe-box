package site.muyin.safebox.model;

import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;

/** 仅供服务端签发受范围约束的 Cookie，不直接序列化为公开接口响应。 */
public record SafeBoxGrantExchange(SafeBoxGrant grant, SafeBoxRule rule) {
}
