package user

type UserResponse struct {
	UserId    uint32 `json:"user_id"`
	UserName  string `json:"user_name"`
	FirstName string `json:"first_name"`
	LastName  string `json:"last_name"`
}

// ToUserResponse leaves out the password hash.
func ToUserResponse(u User) UserResponse {
	return UserResponse{UserId: u.UserId, UserName: u.UserName, FirstName: u.FirstName, LastName: u.LastName}
}
