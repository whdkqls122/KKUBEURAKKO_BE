import crypto from 'k6/crypto';
import encoding from 'k6/encoding';
import { JWT_SECRET } from './config.js';

// 앱의 JwtUtil과 같게 Base64 키를 디코딩해 HS256으로 서명
const SECRET_BYTES = encoding.b64decode(JWT_SECRET, 'std');
const HEADER = encoding.b64encode(JSON.stringify({ alg: 'HS256', typ: 'JWT' }), 'rawurl');
const TOKEN_TTL_SECONDS = 60 * 60;

export function createAccessToken(userNumber, role) {
    const now = Math.floor(Date.now() / 1000);
    const payload = encoding.b64encode(
        JSON.stringify({
            category: 'access',
            userNumber: userNumber,
            role: role,
            iat: now,
            exp: now + TOKEN_TTL_SECONDS,
        }),
        'rawurl'
    );
    const signature = crypto.hmac('sha256', SECRET_BYTES, `${HEADER}.${payload}`, 'base64rawurl');
    return `${HEADER}.${payload}.${signature}`;
}

// 시드 사용자 번호: lt-user-0001 ~ lt-user-1000
export function customerNumber(index) {
    return `lt-user-${String(index).padStart(4, '0')}`;
}

export function customerToken(index) {
    return createAccessToken(customerNumber(index), 'CUSTOMER');
}

export function adminToken() {
    return createAccessToken('lt-admin', 'ADMIN');
}