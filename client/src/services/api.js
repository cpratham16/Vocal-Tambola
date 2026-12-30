import axios from 'axios'
import { useAuthStore } from '../store/useAuthStore'

const api = axios.create({
    baseURL: '/api',
    timeout: 10000,
})

// Attach JWT on every request
api.interceptors.request.use((config) => {
    const token = useAuthStore.getState().token
    if (token) {
        config.headers.Authorization = `Bearer ${token}`
    }
    return config
})

// Handle 401 → clear auth
api.interceptors.response.use(
    (res) => res,
    (err) => {
        if (err.response?.status === 401 &&
            err.config?.headers?.Authorization === 'Bearer ' + useAuthStore.getState().token) {
            useAuthStore.getState().clearAuth()
        }
        return Promise.reject(err)
    }
)

export default api
