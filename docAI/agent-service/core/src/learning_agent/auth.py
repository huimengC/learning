"""Adapted: FastAPI security/tutorial004 get_current_user; strict server JWT contract."""

import jwt
from fastapi import HTTPException

from .schemas import Principal


class Authenticator:
    def __init__(self, public_key, issuer, audience):
        self.public_key, self.issuer, self.audience = public_key, issuer, audience

    def authenticate(self, token):
        """验证 Java RS256 签名、签发者、受众、过期时间与 access 用途。"""
        try:
            claims = jwt.decode(
                token,
                self.public_key,
                algorithms=["RS256"],
                issuer=self.issuer,
                audience=self.audience,
                options={"require": ["exp", "iss", "aud", "sub"]},
            )
            if claims.get("token_use") != "access":
                raise jwt.InvalidTokenError("Access token required")
            return Principal(
                user_id=claims["sub"],
                scopes=set(claims.get("scope", "").split()),
                role=claims.get("role", "user").lower(),
                bearer=token,
            )
        except jwt.InvalidTokenError as exc:
            raise HTTPException(
                status_code=401, detail="Invalid access token", headers={"WWW-Authenticate": "Bearer"}
            ) from exc
