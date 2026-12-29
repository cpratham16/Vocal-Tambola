module.exports = {
  root: true,
  env: { browser: true, es2022: true },
  parserOptions: { sourceType: 'module', ecmaFeatures: { jsx: true } },
  plugins: ['react', 'react-hooks'],
  extends: ['eslint:recommended'],
  rules: {
    'react/jsx-uses-vars': 'error',
    'react-hooks/rules-of-hooks': 'error',
    'no-unused-vars': ['error', { args: 'after-used' }],
  },
}
